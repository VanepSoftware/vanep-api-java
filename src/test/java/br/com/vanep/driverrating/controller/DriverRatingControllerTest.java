package br.com.vanep.driverrating.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.enums.LinkOrigin;
import br.com.vanep.clientdriver.enums.RelationshipStatus;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.driverrating.model.DriverRatingModel;
import br.com.vanep.driverrating.repository.DriverRatingRepository;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.MessageSource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class DriverRatingControllerTest {

  @Autowired private WebApplicationContext context;
  @Autowired private UserRepository users;
  @Autowired private ClientRepository clients;
  @Autowired private DriverRepository drivers;
  @Autowired private DriverRatingRepository driverRatings;
  @Autowired private ClientDriverRepository links;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private ContractRepository contracts;
  @Autowired private MessageSource messages;

  private MockMvc mockMvc;

  private String driverToken;
  private String driverUserUid;
  private String clientUserEmail;
  private String clientUserUid;
  private String ratingToken;
  private String clientToken;
  private ClientModel client;
  private int documentSequence;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

    // Driver
    UserModel driverUser = new UserModel();
    driverUser.setType(UserType.DRIVER);
    driverUser.setName("Driver Name");
    driverUser.setEmail("driver@vanep.com");
    driverUser.setDocument("11111111111");
    driverUser.setVerified(true);
    driverUser.setTermsAcceptedAt(Instant.now());
    driverUser = users.save(driverUser);

    DriverModel driver = new DriverModel();
    driver.setUser(driverUser);
    driver.setDisplayName("Trans Vans");
    driver.setApprovalStatus(DriverApprovalStatus.APPROVED);
    driver = drivers.save(driver);
    driverToken = driver.getToken();
    driverUserUid = driverUser.getToken();

    // Client
    UserModel clientUser = new UserModel();
    clientUser.setType(UserType.CLIENT);
    clientUser.setName("Client Name");
    clientUser.setEmail("client@vanep.com");
    clientUser.setDocument("22222222222");
    clientUser.setVerified(true);
    clientUser.setTermsAcceptedAt(Instant.now());
    clientUser = users.save(clientUser);

    clientUserEmail = clientUser.getEmail();
    clientUserUid = clientUser.getToken();

    client = new ClientModel();
    client.setUser(clientUser);
    client = clients.save(client);
    clientToken = client.getToken();

    ClientDriverModel link = new ClientDriverModel();
    link.setClient(client);
    link.setDriver(driver);
    link.setOrigin(LinkOrigin.CLIENT_SEARCH);
    link.setStatus(RelationshipStatus.ACTIVE);
    link = links.save(link);
    giveTheLinkAContract(link, ContractStatus.ACTIVE);

    // Initial Rating
    DriverRatingModel rating = new DriverRatingModel();
    rating.setLink(link);
    rating.setRating(BigDecimal.valueOf(5.00));
    rating.setComment("Great trip!");
    rating = driverRatings.save(rating);
    ratingToken = rating.getToken();
  }

  private JwtRequestPostProcessor adminJwt() {
    return jwt()
        .jwt(t -> t.claim("uid", "admin-uid").claim("roles", List.of("ROLE_ADMIN")))
        .authorities(
            new SimpleGrantedAuthority("ROLE_ADMIN"),
            new SimpleGrantedAuthority("list_driver_ratings"),
            new SimpleGrantedAuthority("show_driver_rating"),
            new SimpleGrantedAuthority("create_driver_rating"),
            new SimpleGrantedAuthority("delete_driver_rating"));
  }

  private JwtRequestPostProcessor clientJwt() {
    return jwt()
        .jwt(
            t ->
                t.claim("uid", clientUserUid)
                    .subject(clientUserEmail)
                    .claim("roles", List.of("ROLE_CLIENT")))
        .authorities(
            new SimpleGrantedAuthority("ROLE_CLIENT"),
            new SimpleGrantedAuthority("create_driver_rating"));
  }

  private JwtRequestPostProcessor driverJwt() {
    return jwt()
        .jwt(
            t ->
                t.claim("uid", driverUserUid)
                    .subject("driver@vanep.com")
                    .claim("roles", List.of("ROLE_DRIVER")))
        .authorities(
            new SimpleGrantedAuthority("ROLE_DRIVER"),
            new SimpleGrantedAuthority("create_client_rating"),
            new SimpleGrantedAuthority("list_client_ratings"),
            new SimpleGrantedAuthority("show_client_rating"));
  }

  private JwtRequestPostProcessor otherClientJwt() {
    return jwt()
        .jwt(
            t ->
                t.claim("uid", "other-client-uid")
                    .subject("other@vanep.com")
                    .claim("roles", List.of("ROLE_CLIENT")))
        .authorities(
            new SimpleGrantedAuthority("ROLE_CLIENT"),
            new SimpleGrantedAuthority("create_driver_rating"));
  }

  @Test
  void createRequiresAuthentication() throws Exception {
    mockMvc
        .perform(post("/api/driver-ratings").contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void createReturns400OnInvalidRatingValue() throws Exception {
    String requestBody =
        """
        {
          "driverToken": "%s",
          "rating": 6.00,
          "comment": "Too high"
        }
        """
            .formatted(driverToken);

    mockMvc
        .perform(
            post("/api/driver-ratings")
                .with(clientJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestBody))
        .andExpect(status().isBadRequest());
  }

  @Test
  void listReturnsPageOfRatings() throws Exception {
    mockMvc
        .perform(get("/api/driver-ratings").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content").isArray())
        .andExpect(jsonPath("$.content[0].token").value(ratingToken));
  }

  @Test
  void listFilterByDriverToken() throws Exception {
    mockMvc
        .perform(get("/api/driver-ratings?driverToken=" + driverToken).with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].driverToken").value(driverToken));
  }

  @Test
  void theRatedDriverCannotListTheirRatings() throws Exception {
    mockMvc
        .perform(get("/api/driver-ratings?driverToken=" + driverToken).with(driverJwt()))
        .andExpect(status().isForbidden());
    mockMvc.perform(get("/api/driver-ratings").with(driverJwt())).andExpect(status().isForbidden());
  }

  @Test
  void theRatedDriverCannotOpenARating() throws Exception {
    mockMvc
        .perform(get("/api/driver-ratings/" + ratingToken).with(driverJwt()))
        .andExpect(status().isForbidden());
  }

  @Test
  void aClientCannotListTheRatingsOfOtherClients() throws Exception {
    mockMvc
        .perform(get("/api/driver-ratings?driverToken=" + driverToken).with(otherClientJwt()))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(get("/api/driver-ratings/" + ratingToken).with(otherClientJwt()))
        .andExpect(status().isForbidden());
  }

  @Test
  void theDriverLinksDoNotRevealWhoRated() throws Exception {
    mockMvc
        .perform(get("/api/client-drivers/me").with(driverJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].clientToken").value(clientToken))
        .andExpect(jsonPath("$[0].rated").doesNotExist())
        .andExpect(jsonPath("$[0].canRate").doesNotExist())
        .andExpect(jsonPath("$[0].rating").doesNotExist());
  }

  @Test
  void aLinkWithoutContractCannotRateAndTheStatusSaysSo() throws Exception {
    String pendingDriverToken = linkTheClientToANewDriver(RelationshipStatus.PENDING);

    mockMvc
        .perform(
            get("/api/driver-ratings/status?driverToken=" + pendingDriverToken).with(clientJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.canRate").value(false));

    mockMvc
        .perform(
            post("/api/driver-ratings")
                .with(clientJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(ratingBody(pendingDriverToken)))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("driver_rating.link.never_contracted"))
        .andExpect(jsonPath("$.detail").value(message("driver_rating.link.never_contracted")));

    assertThat(driverRatings.count()).isEqualTo(1);
  }

  @Test
  void aContractThatWasCancelledBeforeStartingDoesNotLetTheClientRate() throws Exception {
    String driverWithCancelledContract =
        linkTheClientToANewDriver(RelationshipStatus.INACTIVE, ContractStatus.CANCELLED);

    mockMvc
        .perform(
            post("/api/driver-ratings")
                .with(clientJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(ratingBody(driverWithCancelledContract)))
        .andExpect(status().isUnprocessableContent());

    assertThat(driverRatings.count()).isEqualTo(1);
  }

  @Test
  void aDeletedContractDoesNotLetTheClientRate() throws Exception {
    String driverWithDeletedContract = linkTheClientToANewDriver(RelationshipStatus.INACTIVE);
    ClientDriverModel link =
        links
            .findByPair(
                client.getId(), drivers.findByToken(driverWithDeletedContract).get().getId())
            .orElseThrow();
    ContractModel contract = giveTheLinkAContract(link, ContractStatus.ACTIVE);
    contracts.delete(contracts.findByToken(contract.getToken()).orElseThrow());

    mockMvc
        .perform(
            post("/api/driver-ratings")
                .with(clientJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(ratingBody(driverWithDeletedContract)))
        .andExpect(status().isUnprocessableContent());

    assertThat(driverRatings.count()).isEqualTo(1);
  }

  @Test
  void anInactiveLinkWhoseContractEndedCanRate() throws Exception {
    String driverWithEndedContract =
        linkTheClientToANewDriver(RelationshipStatus.INACTIVE, ContractStatus.ENDED);

    mockMvc
        .perform(
            post("/api/driver-ratings")
                .with(clientJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(ratingBody(driverWithEndedContract)))
        .andExpect(status().isCreated());

    assertThat(driverRatings.count()).isEqualTo(2);
  }

  @Test
  void aLinkYoungerThanFiveMinutesCannotRateYet() throws Exception {
    String newDriverToken =
        linkTheClientToANewDriver(RelationshipStatus.ACTIVE, Duration.ZERO, ContractStatus.ACTIVE);

    mockMvc
        .perform(get("/api/driver-ratings/status?driverToken=" + newDriverToken).with(clientJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.rated").value(false))
        .andExpect(jsonPath("$.canRate").value(false));

    mockMvc
        .perform(
            post("/api/driver-ratings")
                .with(clientJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(ratingBody(newDriverToken)))
        .andExpect(status().isUnprocessableContent());

    assertThat(driverRatings.count()).isEqualTo(1);
  }

  @Test
  void theStatusTellsTheClientTheyAlreadyRated() throws Exception {
    mockMvc
        .perform(get("/api/driver-ratings/status?driverToken=" + driverToken).with(clientJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.rated").value(true))
        .andExpect(jsonPath("$.canRate").value(false));
  }

  @Test
  void aClientRatesAnActiveLinkOnceAndTheButtonGoesAway() throws Exception {
    String newDriverToken =
        linkTheClientToANewDriver(RelationshipStatus.ACTIVE, ContractStatus.ACTIVE);
    String statusUrl = "/api/driver-ratings/status?driverToken=" + newDriverToken;

    mockMvc
        .perform(get(statusUrl).with(clientJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.rated").value(false))
        .andExpect(jsonPath("$.canRate").value(true));

    mockMvc
        .perform(
            post("/api/driver-ratings")
                .with(clientJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(ratingBody(newDriverToken)))
        .andExpect(status().isCreated());

    mockMvc
        .perform(get(statusUrl).with(clientJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.rated").value(true))
        .andExpect(jsonPath("$.canRate").value(false));
    assertThat(drivers.findByToken(newDriverToken))
        .get()
        .satisfies(driver -> assertThat(driver.getRating()).isEqualByComparingTo("4.00"));
  }

  @Test
  void theDriverCannotAskTheRatingStatus() throws Exception {
    mockMvc
        .perform(get("/api/driver-ratings/status?driverToken=" + driverToken).with(driverJwt()))
        .andExpect(status().isForbidden());
  }

  @Test
  void theRatingStatusRequiresAuthentication() throws Exception {
    mockMvc
        .perform(get("/api/driver-ratings/status?driverToken=" + driverToken))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void getByTokenReturnsRating() throws Exception {
    mockMvc
        .perform(get("/api/driver-ratings/" + ratingToken).with(clientJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(ratingToken))
        .andExpect(jsonPath("$.rating").value(5.0));
  }

  @Test
  void aRatingCannotBeEdited() throws Exception {
    String requestBody =
        """
        {
          "rating": 1.00,
          "comment": "Changed my mind"
        }
        """;

    mockMvc
        .perform(
            put("/api/driver-ratings/" + ratingToken)
                .with(clientJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestBody))
        .andExpect(status().isMethodNotAllowed());

    assertThat(driverRatings.findByToken(ratingToken))
        .get()
        .satisfies(
            rating -> {
              assertThat(rating.getRating()).isEqualByComparingTo("5.00");
              assertThat(rating.getComment()).isEqualTo("Great trip!");
            });
  }

  @Test
  void theAuthorCannotDeleteTheirRating() throws Exception {
    mockMvc
        .perform(delete("/api/driver-ratings/" + ratingToken).with(clientJwt()))
        .andExpect(status().isForbidden());

    assertThat(driverRatings.count()).isEqualTo(1);
  }

  @Test
  void anotherClientCannotDeleteTheRating() throws Exception {
    mockMvc
        .perform(delete("/api/driver-ratings/" + ratingToken).with(otherClientJwt()))
        .andExpect(status().isForbidden());

    assertThat(driverRatings.count()).isEqualTo(1);
  }

  @Test
  void theAdminRemovesTheRowPhysically() throws Exception {
    mockMvc
        .perform(delete("/api/driver-ratings/" + ratingToken).with(adminJwt()))
        .andExpect(status().isNoContent());

    assertThat(driverRatings.count()).isZero();
  }

  @Test
  void theResponseStillCarriesBothParties() throws Exception {
    mockMvc
        .perform(get("/api/driver-ratings/" + ratingToken).with(clientJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.driverToken").value(driverToken))
        .andExpect(jsonPath("$.driverName").value("Trans Vans"))
        .andExpect(jsonPath("$.clientToken").value(clientToken))
        .andExpect(jsonPath("$.clientName").value("Client Name"))
        .andExpect(jsonPath("$.id").doesNotExist())
        .andExpect(jsonPath("$.clientDriverId").doesNotExist());
  }

  private String linkTheClientToANewDriver(
      RelationshipStatus status, ContractStatus... contractStatuses) {
    return linkTheClientToANewDriver(status, Duration.ofDays(1), contractStatuses);
  }

  private String linkTheClientToANewDriver(
      RelationshipStatus status, Duration linkAge, ContractStatus... contractStatuses) {
    UserModel driverUser = new UserModel();
    driverUser.setType(UserType.DRIVER);
    driverUser.setName("Linked Driver");
    driverUser.setEmail("linked" + (++documentSequence) + "@vanep.com");
    driverUser.setDocument(String.format("4%010d", documentSequence));
    driverUser.setVerified(true);
    driverUser.setTermsAcceptedAt(Instant.now());
    driverUser = users.save(driverUser);

    DriverModel driver = new DriverModel();
    driver.setUser(driverUser);
    driver.setDisplayName(driver.getUser().getName());
    driver.setApprovalStatus(DriverApprovalStatus.APPROVED);
    driver = drivers.save(driver);

    ClientDriverModel link = new ClientDriverModel();
    link.setClient(client);
    link.setDriver(driver);
    link.setOrigin(LinkOrigin.CLIENT_SEARCH);
    link.setStatus(status);
    link = links.save(link);
    jdbc.update(
        "update client_driver set created_at = ? where id = ?",
        Timestamp.from(Instant.now().minus(linkAge)),
        link.getId());
    for (ContractStatus contractStatus : contractStatuses) {
      giveTheLinkAContract(link, contractStatus);
    }
    return driver.getToken();
  }

  private ContractModel giveTheLinkAContract(ClientDriverModel link, ContractStatus status) {
    ContractModel contract = new ContractModel();
    contract.setClientDriver(link);
    contract.setStatus(status);
    contract.setStartsOn(LocalDate.of(2027, 2, 1));
    contract.setEndsOn(LocalDate.of(2027, 12, 1));
    contract.setTotalAmount(new BigDecimal("4200.00"));
    contract.setInstallments(12);
    contract.setDueDay(5);
    return contracts.save(contract);
  }

  private String message(String key) {
    return messages.getMessage(key, null, java.util.Locale.forLanguageTag("pt-BR"));
  }

  private String ratingBody(String driverToken) {
    return """
        {
          "driverToken": "%s",
          "rating": 4.00,
          "comment": "Pontual"
        }
        """
        .formatted(driverToken);
  }

  @Test
  void ratingADriverWithoutALinkIsRefused() throws Exception {
    UserModel strangerUser = new UserModel();
    strangerUser.setType(UserType.DRIVER);
    strangerUser.setName("Stranger Driver");
    strangerUser.setEmail("stranger@vanep.com");
    strangerUser.setDocument("33333333333");
    strangerUser.setVerified(true);
    strangerUser.setTermsAcceptedAt(Instant.now());
    strangerUser = users.save(strangerUser);

    DriverModel stranger = new DriverModel();
    stranger.setUser(strangerUser);
    stranger.setDisplayName(stranger.getUser().getName());
    stranger.setApprovalStatus(DriverApprovalStatus.APPROVED);
    stranger = drivers.save(stranger);

    String requestBody =
        """
        {
          "driverToken": "%s",
          "rating": 5.00,
          "comment": "Nunca andei com este motorista"
        }
        """
            .formatted(stranger.getToken());

    mockMvc
        .perform(
            post("/api/driver-ratings")
                .with(clientJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(requestBody))
        .andExpect(status().isNotFound());
  }

  @Test
  void aClientWhoseEmailChangedStillChecksStatusAndRatesEvenWhenSubBelongsToAnotherAccount()
      throws Exception {
    String newDriverToken =
        linkTheClientToANewDriver(RelationshipStatus.ACTIVE, ContractStatus.ACTIVE);
    JwtRequestPostProcessor staleClient =
        jwt()
            .jwt(
                t ->
                    t.claim("uid", clientUserUid)
                        .subject("driver@vanep.com")
                        .claim("roles", List.of("ROLE_CLIENT")))
            .authorities(
                new SimpleGrantedAuthority("ROLE_CLIENT"),
                new SimpleGrantedAuthority("create_driver_rating"));

    mockMvc
        .perform(get("/api/driver-ratings/status?driverToken=" + newDriverToken).with(staleClient))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.rated").value(false))
        .andExpect(jsonPath("$.canRate").value(true));

    mockMvc
        .perform(
            post("/api/driver-ratings")
                .with(staleClient)
                .contentType(MediaType.APPLICATION_JSON)
                .content(ratingBody(newDriverToken)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.clientToken").value(clientToken));
  }

  @Test
  void statusAndCreateWithoutUidReturn401() throws Exception {
    JwtRequestPostProcessor noUid =
        jwt()
            .jwt(t -> t.subject(clientUserEmail).claim("roles", List.of("ROLE_CLIENT")))
            .authorities(
                new SimpleGrantedAuthority("ROLE_CLIENT"),
                new SimpleGrantedAuthority("create_driver_rating"));

    mockMvc
        .perform(get("/api/driver-ratings/status?driverToken=" + driverToken).with(noUid))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("auth.unauthenticated"));

    mockMvc
        .perform(
            post("/api/driver-ratings")
                .with(noUid)
                .contentType(MediaType.APPLICATION_JSON)
                .content(ratingBody(driverToken)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("auth.unauthenticated"));
  }
}
