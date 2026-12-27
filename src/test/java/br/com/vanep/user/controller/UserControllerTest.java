package br.com.vanep.user.controller;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.assistant.enums.AssistantStatus;
import br.com.vanep.assistant.model.AssistantModel;
import br.com.vanep.assistant.repository.AssistantRepository;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.enums.LinkOrigin;
import br.com.vanep.clientdriver.enums.RelationshipStatus;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class UserControllerTest {
  @Autowired private WebApplicationContext context;
  @Autowired private UserRepository users;
  @Autowired private ClientRepository clients;
  @Autowired private DriverRepository drivers;
  @Autowired private AssistantRepository assistants;
  @Autowired private ClientDriverRepository links;

  private MockMvc mockMvc;
  private UserModel maria;
  private UserModel carlos;
  private UserModel helena;
  private UserModel admin;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

    maria = saveUser("Maria Silva", "maria@example.com", "52998224725", UserType.CLIENT);
    carlos = saveUser("Carlos Souza", "carlos@example.com", "11144477735", UserType.DRIVER);
    helena = saveUser("Helena Lima", "helena@example.com", "39053344705", UserType.ASSISTANT);
    admin = saveUser("Admin Vanep", "admin@example.com", "12345678909", UserType.ADMIN);

    ClientModel client = new ClientModel();
    client.setUser(maria);
    client = clients.save(client);

    DriverModel driver = new DriverModel();
    driver.setUser(carlos);
    driver.setDisplayName(driver.getUser().getName());
    driver = drivers.save(driver);

    ClientDriverModel link = new ClientDriverModel();
    link.setClient(client);
    link.setDriver(driver);
    link.setOrigin(LinkOrigin.CLIENT_SEARCH);
    link.setStatus(RelationshipStatus.ACTIVE);
    links.save(link);

    AssistantModel assistant = new AssistantModel();
    assistant.setUser(helena);
    assistant.setDriver(driver);
    assistant.setStatus(AssistantStatus.ACTIVE);
    assistants.save(assistant);
  }

  private UserModel saveUser(String name, String email, String document, UserType type) {
    UserModel user = new UserModel();
    user.setType(type);
    user.setName(name);
    user.setEmail(email);
    user.setDocument(document);
    user.setPhone("61" + document.substring(0, 9));
    user.setBirthDate(LocalDate.of(1990, 5, 20));
    user.setVerified(true);
    user.setTermsAcceptedAt(Instant.now());
    return users.save(user);
  }

  private JwtRequestPostProcessor jwtWith(String... authorities) {
    return jwt()
        .jwt(token -> token.claim("uid", "caller-uid").claim("roles", List.of("ROLE_ADMIN")))
        .authorities(
            java.util.Arrays.stream(authorities)
                .map(SimpleGrantedAuthority::new)
                .toArray(SimpleGrantedAuthority[]::new));
  }

  private ResultActions search(String body, JwtRequestPostProcessor caller) throws Exception {
    return mockMvc.perform(
        post("/api/users/search")
            .with(caller)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private ResultActions search(String body) throws Exception {
    return search(body, jwtWith("list_users"));
  }

  @Test
  void searchListsEveryNonAdminAccountNewestFirst() throws Exception {
    search("{\"page\":0,\"size\":20}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(3)))
        .andExpect(jsonPath("$.content[0].token").value(helena.getToken()))
        .andExpect(jsonPath("$.content[2].token").value(maria.getToken()))
        .andExpect(jsonPath("$.content[*].token", not(hasItem(admin.getToken()))))
        .andExpect(jsonPath("$.page.totalElements").value(3))
        .andExpect(jsonPath("$.page.totalPages").value(1))
        .andExpect(jsonPath("$.page.number").value(0))
        .andExpect(jsonPath("$.page.size").value(20));
  }

  @Test
  void searchRowCarriesNeitherCpfNorPhone() throws Exception {
    search("{\"page\":0,\"size\":20,\"q\":\"maria\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].name").value("Maria Silva"))
        .andExpect(jsonPath("$.content[0].email").value("maria@example.com"))
        .andExpect(jsonPath("$.content[0].type").value("CLIENT"))
        .andExpect(jsonPath("$.content[0].accountStatus").value(nullValue()))
        .andExpect(jsonPath("$.content[0].createdAt").exists())
        .andExpect(jsonPath("$.content[0].document").doesNotExist())
        .andExpect(jsonPath("$.content[0].phone").doesNotExist());
  }

  @Test
  void searchMatchesPartOfTheEmailIgnoringCase() throws Exception {
    search("{\"page\":0,\"size\":20,\"q\":\"CARLOS@EX\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(1)))
        .andExpect(jsonPath("$.content[0].token").value(carlos.getToken()));
  }

  @Test
  void searchMatchesAWholeCpfWithOrWithoutPunctuation() throws Exception {
    search("{\"page\":0,\"size\":20,\"q\":\"529.982.247-25\"}")
        .andExpect(jsonPath("$.content", hasSize(1)))
        .andExpect(jsonPath("$.content[0].token").value(maria.getToken()));
    search("{\"page\":0,\"size\":20,\"q\":\"52998224725\"}")
        .andExpect(jsonPath("$.content", hasSize(1)));
  }

  @Test
  void searchDoesNotMatchAPartOfTheCpf() throws Exception {
    search("{\"page\":0,\"size\":20,\"q\":\"5299822\"}")
        .andExpect(jsonPath("$.content", hasSize(0)));
  }

  @Test
  void searchNeverFindsAnAdminEvenByItsCpfOrType() throws Exception {
    search("{\"page\":0,\"size\":20,\"q\":\"123.456.789-09\"}")
        .andExpect(jsonPath("$.content", hasSize(0)));
    search("{\"page\":0,\"size\":20,\"type\":\"ADMIN\"}")
        .andExpect(jsonPath("$.content", hasSize(0)));
  }

  @Test
  void searchTreatsLikeWildcardsAsLiteralText() throws Exception {
    search("{\"page\":0,\"size\":20,\"q\":\"%\"}").andExpect(jsonPath("$.content", hasSize(0)));
    search("{\"page\":0,\"size\":20,\"q\":\"_\"}").andExpect(jsonPath("$.content", hasSize(0)));
  }

  @Test
  void searchFiltersByType() throws Exception {
    search("{\"page\":0,\"size\":20,\"type\":\"DRIVER\"}")
        .andExpect(jsonPath("$.content", hasSize(1)))
        .andExpect(jsonPath("$.content[0].token").value(carlos.getToken()));
  }

  @Test
  void searchCombinesTextAndType() throws Exception {
    search("{\"page\":0,\"size\":20,\"q\":\"maria\",\"type\":\"DRIVER\"}")
        .andExpect(jsonPath("$.content", hasSize(0)));
  }

  @Test
  void searchPaginatesOnTheServer() throws Exception {
    search("{\"page\":1,\"size\":2}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(1)))
        .andExpect(jsonPath("$.content[0].token").value(maria.getToken()))
        .andExpect(jsonPath("$.page.number").value(1))
        .andExpect(jsonPath("$.page.totalPages").value(2))
        .andExpect(jsonPath("$.page.totalElements").value(3));
  }

  @Test
  void searchRejectsAnAccountStatusFilterUntilTheStatusExists() throws Exception {
    search("{\"page\":0,\"size\":20,\"accountStatus\":\"SUSPENDED\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("validation.failed"))
        .andExpect(jsonPath("$.errors[0].field").value("accountStatus"))
        .andExpect(jsonPath("$.errors[0].code").value("user.search.account_status.unavailable"));
  }

  @Test
  void searchRejectsPaginationOutsideTheLimits() throws Exception {
    search("{\"page\":-1,\"size\":20}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].code").value("user.search.page.invalid"));
    search("{\"page\":0,\"size\":0}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].code").value("user.search.size.invalid"));
    search("{\"page\":0,\"size\":101}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].code").value("user.search.size.invalid"));
    search("{\"size\":20}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].code").value("user.search.page.required"));
  }

  @Test
  void searchRejectsATextOverTheLimitAndAcceptsOneAtIt() throws Exception {
    search("{\"page\":0,\"size\":20,\"q\":\"" + "a".repeat(201) + "\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].code").value("user.search.query.too_long"));
    search("{\"page\":0,\"size\":20,\"q\":\"" + "a".repeat(200) + "\"}").andExpect(status().isOk());
  }

  @Test
  void searchRejectsAnUnknownTypeAndMalformedJson() throws Exception {
    search("{\"page\":0,\"size\":20,\"type\":\"BOSS\"}").andExpect(status().isBadRequest());
    search("{\"page\":").andExpect(status().isBadRequest());
  }

  @Test
  void searchIsForbiddenWithoutThePermissionAndUnauthorizedWithoutSession() throws Exception {
    search("{\"page\":0,\"size\":20}", jwtWith("show_user")).andExpect(status().isForbidden());
    mockMvc
        .perform(
            post("/api/users/search")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"page\":0,\"size\":20}"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void searchIsNotAvailableThroughGetSoTheQueryNeverReachesTheUrl() throws Exception {
    mockMvc
        .perform(get("/api/users/search").param("q", "52998224725").with(jwtWith("list_users")))
        .andExpect(status().is4xxClientError());
  }

  @Test
  void detailOfAClientShowsTheRegistrationAndItsDriver() throws Exception {
    mockMvc
        .perform(get("/api/users/{token}", maria.getToken()).with(jwtWith("show_user")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(maria.getToken()))
        .andExpect(jsonPath("$.type").value("CLIENT"))
        .andExpect(jsonPath("$.document").value("52998224725"))
        .andExpect(jsonPath("$.phone").value("61529982247"))
        .andExpect(jsonPath("$.birthDate").value("1990-05-20"))
        .andExpect(jsonPath("$.accountStatus").value(nullValue()))
        .andExpect(jsonPath("$.links", hasSize(1)))
        .andExpect(jsonPath("$.links[0].token").value(carlos.getToken()))
        .andExpect(jsonPath("$.links[0].name").value("Carlos Souza"))
        .andExpect(jsonPath("$.links[0].type").value("DRIVER"))
        .andExpect(jsonPath("$.links[0].status").value("ACTIVE"));
  }

  @Test
  void detailOfADriverShowsItsClientsAndAssistants() throws Exception {
    mockMvc
        .perform(get("/api/users/{token}", carlos.getToken()).with(jwtWith("show_user")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.links", hasSize(2)))
        .andExpect(jsonPath("$.links[?(@.type=='CLIENT')].token").value(maria.getToken()))
        .andExpect(jsonPath("$.links[?(@.type=='ASSISTANT')].token").value(helena.getToken()))
        .andExpect(jsonPath("$.links[?(@.type=='ASSISTANT')].status").value("ACTIVE"));
  }

  @Test
  void detailOfAnAssistantShowsItsDriver() throws Exception {
    mockMvc
        .perform(get("/api/users/{token}", helena.getToken()).with(jwtWith("show_user")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.links", hasSize(1)))
        .andExpect(jsonPath("$.links[0].token").value(carlos.getToken()))
        .andExpect(jsonPath("$.links[0].type").value("DRIVER"));
  }

  @Test
  void detailWithoutLinksHasAnEmptyList() throws Exception {
    UserModel lonely =
        saveUser("Sem Vinculo", "lonely@example.com", "98765432100", UserType.CLIENT);
    mockMvc
        .perform(get("/api/users/{token}", lonely.getToken()).with(jwtWith("show_user")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.links", hasSize(0)));
  }

  @Test
  void detailOfAnUnknownTokenAndOfAnAdminIsNotFound() throws Exception {
    mockMvc
        .perform(get("/api/users/{token}", "nope").with(jwtWith("show_user")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("user.account.not_found"));
    mockMvc
        .perform(get("/api/users/{token}", admin.getToken()).with(jwtWith("show_user")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("user.account.not_found"));
  }

  @Test
  void detailOfADeletedAccountIsNotFound() throws Exception {
    users.delete(maria);
    mockMvc
        .perform(get("/api/users/{token}", maria.getToken()).with(jwtWith("show_user")))
        .andExpect(status().isNotFound());
    search("{\"page\":0,\"size\":20,\"q\":\"maria\"}").andExpect(jsonPath("$.content", hasSize(0)));
  }

  @Test
  void detailIsForbiddenWithoutThePermissionAndUnauthorizedWithoutSession() throws Exception {
    mockMvc
        .perform(get("/api/users/{token}", maria.getToken()).with(jwtWith("list_users")))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(get("/api/users/{token}", maria.getToken()))
        .andExpect(status().isUnauthorized());
  }
}
