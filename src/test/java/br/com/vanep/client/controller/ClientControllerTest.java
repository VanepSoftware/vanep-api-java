package br.com.vanep.client.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.address.model.AddressModel;
import br.com.vanep.address.repository.AddressRepository;
import br.com.vanep.city.model.CityModel;
import br.com.vanep.city.repository.CityRepository;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.country.model.CountryModel;
import br.com.vanep.country.repository.CountryRepository;
import br.com.vanep.shared.access.CallerJwt;
import br.com.vanep.state.model.StateModel;
import br.com.vanep.state.repository.StateRepository;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class ClientControllerTest {
  @Autowired private WebApplicationContext context;
  @Autowired private UserRepository users;
  @Autowired private ClientRepository clients;
  @Autowired private AddressRepository addresses;
  @Autowired private CityRepository cities;
  @Autowired private StateRepository states;
  @Autowired private CountryRepository countries;

  private MockMvc mockMvc;

  private String clientToken;
  private String ownerUid;
  private String cityToken;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

    CountryModel country = new CountryModel();
    country.setName("Brasil");
    country.setIsoCode("BR");
    country.setPhoneCode("+55");
    country.setCurrency("BRL");
    country.setLocale("pt-BR");
    country = countries.save(country);

    StateModel state = new StateModel();
    state.setName("São Paulo");
    state.setUf("SP");
    state.setCountry(country);
    state = states.save(state);

    CityModel city = new CityModel();
    city.setState(state);
    city.setName("Campinas");
    city = cities.save(city);
    cityToken = city.getToken();

    UserModel user = new UserModel();
    user.setType(UserType.CLIENT);
    user.setName("Test Client");
    user.setEmail("client@vanep.com");
    user.setDocument("12345678901");
    user.setVerified(true);
    user.setTermsAcceptedAt(Instant.now());
    user = users.save(user);

    ownerUid = user.getToken();

    ClientModel client = new ClientModel();
    client.setUser(user);
    client = clients.save(client);

    clientToken = client.getToken();
  }

  private JwtRequestPostProcessor adminJwt() {
    return CallerJwt.of(UserType.ADMIN, "admin-uid");
  }

  private JwtRequestPostProcessor ownerJwt() {
    return CallerJwt.of(UserType.CLIENT, ownerUid);
  }

  private JwtRequestPostProcessor otherClientJwt() {
    return CallerJwt.of(UserType.CLIENT, "other-uid");
  }

  private JwtRequestPostProcessor driverJwt(String driverUid) {
    return CallerJwt.of(UserType.DRIVER, driverUid);
  }

  private AddressModel persistLinkedHomeAddress() {
    CityModel city = cities.findByToken(cityToken).orElseThrow();

    AddressModel address = new AddressModel();
    address.setCity(city);
    address.setNeighborhood("Centro");
    address.setZipCode("13015904");
    address.setStreet("Rua Barão de Jaguara");
    address.setNumber("1481");
    address.setComplement("Apto 12");
    address = addresses.save(address);

    UserModel owner = users.findByToken(ownerUid).orElseThrow();
    owner.setAddressId(address.getId());
    users.save(owner);
    return address;
  }

  @ParameterizedTest
  @ValueSource(strings = {"PATCH", "DELETE"})
  void adminCannotChangeNorRemoveTheClient(String method) throws Exception {
    mockMvc
        .perform(
            request(HttpMethod.valueOf(method), "/api/clients/{token}", clientToken)
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Outro Nome\"}"))
        .andExpect(status().isMethodNotAllowed())
        .andExpect(jsonPath("$.code").value("request.method_not_allowed"));

    ClientModel client = clients.findByToken(clientToken).orElseThrow();
    assertThat(client.getUser().getName()).isEqualTo("Test Client");
  }

  @Test
  void listRequiresAuthentication() throws Exception {
    mockMvc.perform(get("/api/clients")).andExpect(status().isUnauthorized());
  }

  @Test
  void listForbidsNonAdmin() throws Exception {
    mockMvc.perform(get("/api/clients").with(ownerJwt())).andExpect(status().isForbidden());
  }

  @Test
  void listReturnsPageForAdmin() throws Exception {
    mockMvc
        .perform(get("/api/clients").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(jsonPath("$.content[0].token").value(clientToken))
        .andExpect(jsonPath("$.content[0].address").value(nullValue()))
        .andExpect(jsonPath("$.content[0].addressToken").doesNotExist());
  }

  @Test
  void listReturnsNestedAddressNotAddressToken() throws Exception {
    AddressModel address = persistLinkedHomeAddress();

    mockMvc
        .perform(get("/api/clients").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].address.token").value(address.getToken()))
        .andExpect(jsonPath("$.content[0].address.street").value("Rua Barão de Jaguara"))
        .andExpect(jsonPath("$.content[0].addressToken").doesNotExist());
  }

  @Test
  void noAnswerCarriesARatingOfTheClient() throws Exception {
    mockMvc
        .perform(get("/api/clients").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].token").value(clientToken))
        .andExpect(jsonPath("$.content[0].rating").doesNotHaveJsonPath());
    mockMvc
        .perform(get("/api/clients/" + clientToken).with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.rating").doesNotHaveJsonPath());
    mockMvc
        .perform(get("/api/clients/me").with(ownerJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.rating").doesNotHaveJsonPath());
  }

  @Test
  void clientsCannotBeRated() throws Exception {
    mockMvc.perform(get("/api/client-ratings").with(adminJwt())).andExpect(status().isNotFound());
  }

  @Test
  void getByTokenRequiresAuthentication() throws Exception {
    mockMvc.perform(get("/api/clients/" + clientToken)).andExpect(status().isUnauthorized());
  }

  @Test
  void getByTokenReturns200ForAdmin() throws Exception {
    mockMvc
        .perform(get("/api/clients/" + clientToken).with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(clientToken))
        .andExpect(jsonPath("$.email").value("client@vanep.com"));
  }

  @Test
  void getByTokenReturnsNestedAddressNotAddressToken() throws Exception {
    AddressModel address = persistLinkedHomeAddress();

    mockMvc
        .perform(get("/api/clients/" + clientToken).with(ownerJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.address.token").value(address.getToken()))
        .andExpect(jsonPath("$.address.zipCode").value("13015904"))
        .andExpect(jsonPath("$.address.street").value("Rua Barão de Jaguara"))
        .andExpect(jsonPath("$.address.number").value("1481"))
        .andExpect(jsonPath("$.address.complement").value("Apto 12"))
        .andExpect(jsonPath("$.address.neighborhood").value("Centro"))
        .andExpect(jsonPath("$.address.district").doesNotExist())
        .andExpect(jsonPath("$.address.cityToken").value(cityToken))
        .andExpect(jsonPath("$.address.cityName").value("Campinas"))
        .andExpect(jsonPath("$.address.stateUf").value("SP"))
        .andExpect(jsonPath("$.addressToken").doesNotExist());
  }

  @Test
  void getByTokenReturns200ForOwner() throws Exception {
    mockMvc
        .perform(get("/api/clients/" + clientToken).with(ownerJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(clientToken))
        .andExpect(jsonPath("$.address").value(nullValue()))
        .andExpect(jsonPath("$.addressToken").doesNotExist());
  }

  @Test
  void getByTokenReturns403ForOtherClient() throws Exception {
    mockMvc
        .perform(get("/api/clients/" + clientToken).with(otherClientJwt()))
        .andExpect(status().isForbidden());
  }

  @Test
  void getByTokenReturns404WhenMissing() throws Exception {
    mockMvc
        .perform(get("/api/clients/doesnotexist").with(adminJwt()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("client.profile.not_found"));
  }

  @Test
  void meRequiresAuthentication() throws Exception {
    mockMvc.perform(get("/api/clients/me")).andExpect(status().isUnauthorized());
  }

  @Test
  void meReturnsNullAddressWhenClientHasNone() throws Exception {
    mockMvc
        .perform(get("/api/clients/me").with(ownerJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(clientToken))
        .andExpect(jsonPath("$.user.email").value("client@vanep.com"))
        .andExpect(jsonPath("$.user.document").value("12345678901"))
        .andExpect(jsonPath("$.user.type").value("CLIENT"))
        .andExpect(jsonPath("$.address").value(nullValue()))
        .andExpect(jsonPath("$.addressToken").doesNotExist());
  }

  @Test
  void meReturnsNestedAddressWhenLinked() throws Exception {
    AddressModel address = persistLinkedHomeAddress();

    mockMvc
        .perform(get("/api/clients/me").with(ownerJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.address.token").value(address.getToken()))
        .andExpect(jsonPath("$.address.zipCode").value("13015904"))
        .andExpect(jsonPath("$.address.street").value("Rua Barão de Jaguara"))
        .andExpect(jsonPath("$.address.number").value("1481"))
        .andExpect(jsonPath("$.address.complement").value("Apto 12"))
        .andExpect(jsonPath("$.address.neighborhood").value("Centro"))
        .andExpect(jsonPath("$.address.district").doesNotExist())
        .andExpect(jsonPath("$.address.cityToken").value(cityToken))
        .andExpect(jsonPath("$.address.cityName").value("Campinas"))
        .andExpect(jsonPath("$.address.stateUf").value("SP"))
        .andExpect(jsonPath("$.addressToken").doesNotExist());
  }

  @Test
  void meReturns403ForDriverUid() throws Exception {
    UserModel driverUser = new UserModel();
    driverUser.setType(UserType.DRIVER);
    driverUser.setName("Driver");
    driverUser.setEmail("driver@vanep.com");
    driverUser.setDocument("98765432100");
    driverUser.setVerified(true);
    final String driverUid = users.save(driverUser).getToken();

    mockMvc
        .perform(get("/api/clients/me").with(driverJwt(driverUid)))
        .andExpect(status().isForbidden());
  }
}
