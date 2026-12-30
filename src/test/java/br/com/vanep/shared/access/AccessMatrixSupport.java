package br.com.vanep.shared.access;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.assistant.model.AssistantModel;
import br.com.vanep.assistant.repository.AssistantRepository;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.enums.LinkOrigin;
import br.com.vanep.clientdriver.enums.RelationshipStatus;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * Calls every route of a resource as each kind of caller. The status of a granted route may be a
 * business error: it still proves that the caller got past the access rule.
 */
@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public abstract class AccessMatrixSupport {

  protected enum Caller {
    ADMIN,
    DRIVER,
    OTHER_DRIVER,
    CLIENT,
    OTHER_CLIENT,
    ASSISTANT,
    OTHER_ASSISTANT,
    SIGNED_OUT
  }

  protected static final String REJECTION =
      "{\"status\": \"REJECTED\", \"rejectionReasonCode\": \"ILLEGIBLE\", \"version\": 0}";

  protected record Route(
      String name,
      int grantedStatus,
      Supplier<AbstractMockHttpServletRequestBuilder<?>> request,
      Set<Caller> granted) {

    @Override
    public String toString() {
      return name;
    }
  }

  @Autowired protected WebApplicationContext context;
  @Autowired protected UserRepository users;
  @Autowired protected DriverRepository drivers;
  @Autowired protected ClientRepository clients;
  @Autowired protected AssistantRepository assistants;
  @Autowired protected ClientDriverRepository links;

  protected MockMvc mockMvc;
  protected UserModel admin;
  protected DriverModel driver;
  protected DriverModel otherDriver;
  protected ClientModel client;
  protected ClientModel otherClient;
  protected AssistantModel assistant;
  protected AssistantModel otherAssistant;

  protected abstract List<Route> routes();

  protected abstract void createRecords();

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    admin = createUser(UserType.ADMIN, "admin", "10000000001");
    driver = createDriver("driver", "10000000002");
    otherDriver = createDriver("other-driver", "10000000003");
    client = createClient("client", "10000000004");
    otherClient = createClient("other-client", "10000000005");
    assistant = createAssistant("assistant", "10000000006");
    otherAssistant = createAssistant("other-assistant", "10000000007");
    createRecords();
  }

  Stream<Arguments> cells() {
    return routes().stream()
        .flatMap(route -> Stream.of(Caller.values()).map(caller -> Arguments.of(route, caller)));
  }

  @ParameterizedTest(name = "{0} as {1}")
  @MethodSource("cells")
  void answersEachCaller(Route route, Caller caller) throws Exception {
    AbstractMockHttpServletRequestBuilder<?> request = route.request().get();
    if (caller == Caller.SIGNED_OUT) {
      mockMvc.perform(request).andExpect(status().isUnauthorized());
      return;
    }
    request.with(CallerJwt.of(userOf(caller)));
    if (route.granted().contains(caller)) {
      mockMvc.perform(request).andExpect(status().is(route.grantedStatus()));
      return;
    }
    mockMvc
        .perform(request)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("auth.forbidden"));
  }

  protected static Route route(
      String name,
      int grantedStatus,
      Supplier<AbstractMockHttpServletRequestBuilder<?>> request,
      Caller... granted) {
    return new Route(name, grantedStatus, request, Set.of(granted));
  }

  protected static MockHttpServletRequestBuilder json(
      MockHttpServletRequestBuilder request, String body) {
    return request.contentType(MediaType.APPLICATION_JSON).content(body);
  }

  protected static AbstractMockHttpServletRequestBuilder<?> upload(String path, String token) {
    return MockMvcRequestBuilders.multipart(path, token)
        .file(new MockMultipartFile("file", "file.txt", "text/plain", "not a media".getBytes()));
  }

  protected UserModel userOf(Caller caller) {
    return switch (caller) {
      case ADMIN -> admin;
      case DRIVER -> driver.getUser();
      case OTHER_DRIVER -> otherDriver.getUser();
      case CLIENT -> client.getUser();
      case OTHER_CLIENT -> otherClient.getUser();
      case ASSISTANT -> assistant.getUser();
      case OTHER_ASSISTANT -> otherAssistant.getUser();
      case SIGNED_OUT -> throw new IllegalArgumentException("A signed-out caller has no user");
    };
  }

  protected ClientDriverModel createLink(ClientModel linkedClient, DriverModel linkedDriver) {
    ClientDriverModel link = new ClientDriverModel();
    link.setClient(linkedClient);
    link.setDriver(linkedDriver);
    link.setOrigin(LinkOrigin.CLIENT_SEARCH);
    link.setStatus(RelationshipStatus.ACTIVE);
    return links.save(link);
  }

  protected void approve(DriverModel pending) {
    pending.setApprovalStatus(DriverApprovalStatus.APPROVED);
    drivers.save(pending);
  }

  private UserModel createUser(UserType type, String name, String document) {
    UserModel user = new UserModel();
    user.setType(type);
    user.setName(name);
    user.setEmail(name + "@vanep.com");
    user.setDocument(document);
    user.setVerified(true);
    user.setTermsAcceptedAt(Instant.now());
    return users.save(user);
  }

  private DriverModel createDriver(String name, String document) {
    DriverModel created = new DriverModel();
    created.setUser(createUser(UserType.DRIVER, name, document));
    created.setDisplayName(name);
    return drivers.save(created);
  }

  private ClientModel createClient(String name, String document) {
    ClientModel created = new ClientModel();
    created.setUser(createUser(UserType.CLIENT, name, document));
    return clients.save(created);
  }

  protected AssistantModel createAssistant(String name, String document) {
    AssistantModel created = new AssistantModel();
    created.setUser(createUser(UserType.ASSISTANT, name, document));
    return assistants.save(created);
  }
}
