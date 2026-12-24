package br.com.vanep.client.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.address.model.AddressModel;
import br.com.vanep.address.repository.AddressRepository;
import br.com.vanep.auth.mail.MailService;
import br.com.vanep.city.model.CityModel;
import br.com.vanep.city.repository.CityRepository;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.country.model.CountryModel;
import br.com.vanep.country.repository.CountryRepository;
import br.com.vanep.state.model.StateModel;
import br.com.vanep.state.repository.StateRepository;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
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

  @MockitoSpyBean private MailService mail;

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
    client.setRating(new BigDecimal("3.5"));
    client = clients.save(client);

    clientToken = client.getToken();
  }

  private JwtRequestPostProcessor adminJwt() {
    return jwt()
        .jwt(t -> t.claim("uid", "admin-uid").claim("roles", List.of("ROLE_ADMIN")))
        .authorities(
            new SimpleGrantedAuthority("ROLE_ADMIN"),
            new SimpleGrantedAuthority("list_clients"),
            new SimpleGrantedAuthority("show_client"),
            new SimpleGrantedAuthority("delete_client"));
  }

  private JwtRequestPostProcessor adminWithUpdateJwt() {
    return jwt()
        .jwt(t -> t.claim("uid", "admin-uid").claim("roles", List.of("ROLE_ADMIN")))
        .authorities(
            new SimpleGrantedAuthority("ROLE_ADMIN"), new SimpleGrantedAuthority("update_client"));
  }

  private JwtRequestPostProcessor ownerJwt() {
    return jwt()
        .jwt(t -> t.claim("uid", ownerUid).claim("roles", List.of("ROLE_CLIENT")))
        .authorities(new SimpleGrantedAuthority("ROLE_CLIENT"));
  }

  private JwtRequestPostProcessor otherClientJwt() {
    return jwt()
        .jwt(t -> t.claim("uid", "other-uid").claim("roles", List.of("ROLE_CLIENT")))
        .authorities(new SimpleGrantedAuthority("ROLE_CLIENT"));
  }

  private JwtRequestPostProcessor driverJwt(String driverUid) {
    return jwt()
        .jwt(t -> t.claim("uid", driverUid).claim("roles", List.of("ROLE_DRIVER")))
        .authorities(new SimpleGrantedAuthority("ROLE_DRIVER"));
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

  private MockHttpServletRequestBuilder patchClient(String body) {
    return patch("/api/clients/" + clientToken)
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  private String changeEmailAsAdminAndCaptureToken(String newEmail) throws Exception {
    mockMvc
        .perform(patchClient("{\"email\":\"" + newEmail + "\"}").with(adminWithUpdateJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.email").value("client@vanep.com"));

    ArgumentCaptor<Map<String, Object>> variables = ArgumentCaptor.captor();
    verify(mail).send(eq(newEmail), anyString(), eq("email/email-change"), variables.capture());
    String link = variables.getValue().get("link").toString();
    return link.substring(link.indexOf("token=") + "token=".length());
  }

  private void assertClientIsUntouched() {
    ClientModel client = clients.findByToken(clientToken).orElseThrow();
    assertThat(client.getRating()).isEqualByComparingTo("3.5");
    assertThat(client.isActive()).isTrue();
    assertUserIsUntouched();
  }

  private void assertUserIsUntouched() {
    UserModel owner = users.findByToken(ownerUid).orElseThrow();
    assertThat(owner.getName()).isEqualTo("Test Client");
    assertThat(owner.getEmail()).isEqualTo("client@vanep.com");
    assertThat(owner.getPendingEmail()).isNull();
    assertThat(owner.isVerified()).isTrue();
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
  void getByTokenReturns200ForCallerWithShowClientPermissionOnly() throws Exception {
    JwtRequestPostProcessor withShowClient =
        jwt()
            .jwt(t -> t.claim("uid", "other-uid"))
            .authorities(new SimpleGrantedAuthority("show_client"));

    mockMvc
        .perform(get("/api/clients/" + clientToken).with(withShowClient))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(clientToken));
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
  void updateRequiresAuthentication() throws Exception {
    mockMvc
        .perform(
            patch("/api/clients/" + clientToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void updateNoLongerWritesThePhotoFromAString() throws Exception {
    mockMvc
        .perform(
            patch("/api/clients/" + clientToken)
                .with(adminWithUpdateJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"photo\":\"https://example.com/photo.jpg\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(clientToken))
        .andExpect(jsonPath("$.photo").doesNotExist())
        .andExpect(jsonPath("$.address").value(nullValue()))
        .andExpect(jsonPath("$.addressToken").doesNotExist());
  }

  @Test
  void updateIgnoresAddressTokenAndDoesNotLinkCatalog() throws Exception {
    CityModel city = cities.findByToken(cityToken).orElseThrow();
    AddressModel catalog = new AddressModel();
    catalog.setCity(city);
    catalog.setZipCode("01310100");
    catalog.setStreet("Avenida Paulista");
    catalog.setNumber("1000");
    catalog = addresses.save(catalog);

    mockMvc
        .perform(
            patch("/api/clients/" + clientToken)
                .with(adminWithUpdateJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"addressToken\":\"" + catalog.getToken() + "\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.photo").doesNotExist())
        .andExpect(jsonPath("$.address").value(nullValue()))
        .andExpect(jsonPath("$.addressToken").doesNotExist());

    mockMvc
        .perform(get("/api/clients/me").with(ownerJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.address").value(nullValue()));
  }

  @Test
  void updateReturns403ForOtherClient() throws Exception {
    mockMvc
        .perform(
            patch("/api/clients/" + clientToken)
                .with(otherClientJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void updateReturns403ForAdminWithoutUpdatePermission() throws Exception {
    mockMvc
        .perform(
            patch("/api/clients/" + clientToken)
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void updateReturns200ForAdminWithUpdatePermission() throws Exception {
    mockMvc
        .perform(
            patch("/api/clients/" + clientToken)
                .with(adminWithUpdateJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Nome Editado\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(clientToken))
        .andExpect(jsonPath("$.name").value("Nome Editado"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"name\":\"Outro Nome\"}",
        "{\"email\":\"maria@gmail.com\"}",
        "{\"active\":false}"
      })
  void updateReturns403ForTheOwnerAndChangesNothing(String body) throws Exception {
    mockMvc.perform(patchClient(body).with(ownerJwt())).andExpect(status().isForbidden());

    assertClientIsUntouched();
    verify(mail, never()).send(anyString(), anyString(), anyString(), anyMap());
  }

  @ParameterizedTest
  @ValueSource(strings = {"{\"rating\":5.0}", "{\"name\":\"Outro Nome\",\"rating\":5.0}"})
  void updateRejectsRatingWith400ForTheOwnerAndChangesNothing(String body) throws Exception {
    mockMvc
        .perform(patchClient(body).with(ownerJwt()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("request.body_unreadable"));

    assertClientIsUntouched();
    verify(mail, never()).send(anyString(), anyString(), anyString(), anyMap());
  }

  @ParameterizedTest
  @ValueSource(strings = {"{\"rating\":5.0}", "{\"name\":\"Nome Editado\",\"rating\":5.0}"})
  void updateRejectsRatingWith400ForAdminAndChangesNothing(String body) throws Exception {
    mockMvc
        .perform(patchClient(body).with(adminWithUpdateJwt()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("request.body_unreadable"));

    assertClientIsUntouched();
  }

  @Test
  void updateOfASingleFieldLeavesEveryOtherFieldUnchanged() throws Exception {
    mockMvc
        .perform(patchClient("{\"active\":false}").with(adminWithUpdateJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.active").value(false));

    ClientModel client = clients.findByToken(clientToken).orElseThrow();
    assertThat(client.isActive()).isFalse();
    assertThat(client.getRating()).isEqualByComparingTo("3.5");
    assertUserIsUntouched();
  }

  @Test
  void updateOfTheEmailOnlyTakesEffectAfterTheConfirmation() throws Exception {
    String verificationToken = changeEmailAsAdminAndCaptureToken("nova@vanep.com");

    UserModel pending = users.findByToken(ownerUid).orElseThrow();
    assertThat(pending.getEmail()).isEqualTo("client@vanep.com");
    assertThat(pending.getPendingEmail()).isEqualTo("nova@vanep.com");
    assertThat(pending.isVerified()).isTrue();

    mockMvc
        .perform(get("/verify-email").param("token", verificationToken))
        .andExpect(redirectedUrl("/login?verified"));

    UserModel confirmed = users.findByToken(ownerUid).orElseThrow();
    assertThat(confirmed.getEmail()).isEqualTo("nova@vanep.com");
    assertThat(confirmed.getPendingEmail()).isNull();
    assertThat(confirmed.isVerified()).isTrue();
  }

  @Test
  void updateOfTheEmailKeepsAnUnverifiedAccountUnverifiedUntilTheConfirmation() throws Exception {
    UserModel owner = users.findByToken(ownerUid).orElseThrow();
    owner.setVerified(false);
    users.save(owner);

    String verificationToken = changeEmailAsAdminAndCaptureToken("nova@vanep.com");
    assertThat(users.findByToken(ownerUid).orElseThrow().isVerified()).isFalse();

    mockMvc
        .perform(get("/verify-email").param("token", verificationToken))
        .andExpect(redirectedUrl("/login?verified"));

    UserModel confirmed = users.findByToken(ownerUid).orElseThrow();
    assertThat(confirmed.getEmail()).isEqualTo("nova@vanep.com");
    assertThat(confirmed.isVerified()).isTrue();
  }

  @Test
  void updateOfTheEmailIsNotBlockedByTheSelfServiceCooldown() throws Exception {
    UserModel owner = users.findByToken(ownerUid).orElseThrow();
    owner.setLastEmailChangeAt(Instant.now().minus(1, ChronoUnit.DAYS));
    users.save(owner);

    changeEmailAsAdminAndCaptureToken("nova@vanep.com");

    assertThat(users.findByToken(ownerUid).orElseThrow().getPendingEmail())
        .isEqualTo("nova@vanep.com");
  }

  @Test
  void updateOfTheEmailTwiceInARowIsThrottledAndSavesNothing() throws Exception {
    changeEmailAsAdminAndCaptureToken("primeira@vanep.com");

    mockMvc
        .perform(
            patchClient("{\"name\":\"Outro Nome\",\"email\":\"segunda@vanep.com\"}")
                .with(adminWithUpdateJwt()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("user.profile.email.resend.cooldown"))
        .andExpect(jsonPath("$.field").value("email"))
        .andExpect(jsonPath("$.retryAfter").exists());

    UserModel owner = users.findByToken(ownerUid).orElseThrow();
    assertThat(owner.getPendingEmail()).isEqualTo("primeira@vanep.com");
    assertThat(owner.getName()).isEqualTo("Test Client");
  }

  @Test
  void updateWithTheCurrentEmailKeepsThePendingOneAndSavesTheOtherFields() throws Exception {
    changeEmailAsAdminAndCaptureToken("nova@vanep.com");

    mockMvc
        .perform(
            patchClient("{\"name\":\"Outro Nome\",\"email\":\"client@vanep.com\"}")
                .with(adminWithUpdateJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Outro Nome"))
        .andExpect(jsonPath("$.email").value("client@vanep.com"));

    assertThat(users.findByToken(ownerUid).orElseThrow().getPendingEmail())
        .isEqualTo("nova@vanep.com");
    verify(mail, times(1)).send(anyString(), anyString(), anyString(), anyMap());
  }

  @Test
  void updateWithADuplicateEmailReturns409AndSavesNothing() throws Exception {
    UserModel other = new UserModel();
    other.setType(UserType.CLIENT);
    other.setName("Other");
    other.setEmail("ocupado@vanep.com");
    other.setDocument("98765432100");
    users.save(other);

    mockMvc
        .perform(
            patchClient(
                    "{\"name\":\"Outro Nome\",\"email\":\"ocupado@vanep.com\",\"active\":false}")
                .with(adminWithUpdateJwt()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("client.email.duplicate"))
        .andExpect(jsonPath("$.field").value("email"));

    assertClientIsUntouched();
    verify(mail, never()).send(anyString(), anyString(), anyString(), anyMap());
  }

  @ParameterizedTest
  @ValueSource(strings = {"{\"email\":null}", "{\"email\":\"\"}"})
  void updateWithAnEmptyEmailReturns400(String body) throws Exception {
    mockMvc
        .perform(patchClient(body).with(adminWithUpdateJwt()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("client.email.required"));

    assertClientIsUntouched();
  }

  @Test
  void updateReturns404ForAdminWhenMissing() throws Exception {
    mockMvc
        .perform(
            patch("/api/clients/doesnotexist")
                .with(adminWithUpdateJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("client.profile.not_found"));
  }

  @Test
  void updateReturns403ForNonExistentToken() throws Exception {
    mockMvc
        .perform(
            patch("/api/clients/doesnotexist")
                .with(ownerJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void deleteRequiresAuthentication() throws Exception {
    mockMvc.perform(delete("/api/clients/" + clientToken)).andExpect(status().isUnauthorized());
  }

  @Test
  void deleteForbidsNonAdmin() throws Exception {
    mockMvc
        .perform(delete("/api/clients/" + clientToken).with(ownerJwt()))
        .andExpect(status().isForbidden());
  }

  @Test
  void deleteReturns204ForAdmin() throws Exception {
    mockMvc
        .perform(delete("/api/clients/" + clientToken).with(adminJwt()))
        .andExpect(status().isNoContent());
  }

  @Test
  void deleteKeepsTheUserHomeAddress() throws Exception {
    AddressModel address = persistLinkedHomeAddress();
    String addressToken = address.getToken();

    mockMvc
        .perform(delete("/api/clients/" + clientToken).with(adminJwt()))
        .andExpect(status().isNoContent());

    assertThat(addresses.findByToken(addressToken)).isPresent();
  }

  @Test
  void deleteReturns404WhenMissing() throws Exception {
    mockMvc
        .perform(delete("/api/clients/doesnotexist").with(adminJwt()))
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
