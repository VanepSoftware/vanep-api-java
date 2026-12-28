package br.com.vanep.proposal.controller;

import static br.com.vanep.proposal.controller.ProposalControllerFixtures.proposalBody;
import static br.com.vanep.proposal.controller.ProposalControllerFixtures.proposalItemBody;
import static br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.address.model.AddressModel;
import br.com.vanep.address.repository.AddressRepository;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.school.model.SchoolModel;
import br.com.vanep.school.repository.SchoolRepository;
import br.com.vanep.schooltransportcredential.SchoolTransportCredentialFixtures;
import br.com.vanep.schooltransportcredential.service.SchoolTransportCredentialService;
import br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures;
import br.com.vanep.shared.time.PersonAges;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.vehicle.model.VehicleModel;
import br.com.vanep.vehicle.repository.VehicleRepository;
import br.com.vanep.vehicledocument.enums.VehicleDocumentType;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.MessageSource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class DriverProposalControllerTest {

  private static final String REQUESTS = "/api/drivers/me/service-requests";
  private static final String PROPOSALS = "/api/drivers/me/proposals";

  private final ObjectMapper objectMapper = new ObjectMapper();

  @Autowired private WebApplicationContext context;
  @Autowired private MessageSource messages;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private AddressRepository addresses;
  @Autowired private SchoolRepository schools;
  @Autowired private DriverRepository drivers;

  private MockMvc mockMvc;
  private ServiceRequestControllerFixtures fixtures;
  private ProposalControllerFixtures proposalFixtures;
  private SchoolTransportCredentialFixtures credentials;
  private ClientModel ana;
  private DriverModel carlos;
  private UserModel carlosUser;
  private DependentModel lucas;
  private VehicleModel van;
  private String requestToken;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    fixtures = new ServiceRequestControllerFixtures(context);
    proposalFixtures = new ProposalControllerFixtures(context);
    credentials = new SchoolTransportCredentialFixtures(context);
    ana = fixtures.createReadyClient("Ana Souza", "ana@vanep.com", "11144477735");
    carlos = fixtures.createAvailableDriver("Carlos Lima", "carlos@vanep.com", "52998224725");
    carlosUser = carlos.getUser();
    lucas = fixtures.createDependentGoingEveryWeekday(ana, "Lucas Souza", LocalDate.of(2016, 5, 4));
    van = proposalFixtures.createVehicle(carlos, "VAN1A23");
    requestToken = fixtures.sendRequest(ana, carlos, lucas);
  }

  @Test
  void requiresAuthentication() throws Exception {
    mockMvc
        .perform(postJson(chainOf(requestToken), validBody()))
        .andExpect(status().isUnauthorized());
    mockMvc.perform(get(chainOf(requestToken))).andExpect(status().isUnauthorized());
    mockMvc.perform(get(PROPOSALS + "/unknown")).andExpect(status().isUnauthorized());
    mockMvc.perform(post(PROPOSALS + "/unknown/withdraw")).andExpect(status().isUnauthorized());
    mockMvc.perform(post(PROPOSALS + "/unknown/keep")).andExpect(status().isUnauthorized());
  }

  @Test
  void aClientCannotUseTheDriverSurface() throws Exception {
    String proposalToken = proposalFixtures.sendProposal(carlos, requestToken, van, lucas);
    UserModel client = ana.getUser();

    mockMvc
        .perform(postJson(chainOf(requestToken), validBody()).with(as(client)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.detail").value(message("user.type.forbidden")));
    mockMvc.perform(get(chainOf(requestToken)).with(as(client))).andExpect(status().isForbidden());
    mockMvc
        .perform(get(PROPOSALS + "/" + proposalToken).with(as(client)))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(post(PROPOSALS + "/" + proposalToken + "/withdraw").with(as(client)))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(post(PROPOSALS + "/" + proposalToken + "/keep").with(as(client)))
        .andExpect(status().isForbidden());
    assertThat(proposalStatuses()).containsExactly("SENT");
  }

  @Test
  void sendsTheFirstVersionAndAnswersTheRequest() throws Exception {
    String body =
        mockMvc
            .perform(postJson(chainOf(requestToken), validBody()).with(as(carlosUser)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.token").isNotEmpty())
            .andExpect(jsonPath("$.serviceRequestToken").value(requestToken))
            .andExpect(jsonPath("$.version").value(1))
            .andExpect(jsonPath("$.status").value("SENT"))
            .andExpect(jsonPath("$.validUntil").isNotEmpty())
            .andExpect(jsonPath("$.totalAmount").value(4200.00))
            .andExpect(jsonPath("$.vehicle.plate").value("VAN1A23"))
            .andExpect(jsonPath("$.vehicle.token").value(van.getToken()))
            .andExpect(jsonPath("$.awaitingCredentials").value(false))
            .andExpect(jsonPath("$.pendingCredentials").isEmpty())
            .andExpect(jsonPath("$.items[0].dependentToken").value(lucas.getToken()))
            .andExpect(jsonPath("$.items[0].dependentName").doesNotExist())
            .andExpect(jsonPath("$.items[0].dependentFirstName").value("Lucas"))
            .andExpect(jsonPath("$.items[0].pickupAddress").doesNotExist())
            .andExpect(jsonPath("$.items[0].slots.length()").value(10))
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertThat(body).doesNotContain("Souza").doesNotContain("Rua A").doesNotContain("13015904");
    assertThat(requestStatus()).isEqualTo("ANSWERED");
  }

  @Test
  void returnsSchoolAgeAndWaitToleranceWithoutPickupAddressAcrossDriverRoutes() throws Exception {
    SchoolModel school = schools.findById(lucas.getSchoolId()).orElseThrow();
    AddressModel schoolAddress = new AddressModel();
    schoolAddress.setCity(school.getCity());
    schoolAddress.setZipCode("13073000");
    schoolAddress.setStreet("Avenida Brasil");
    schoolAddress.setNumber("500");
    schoolAddress.setNeighborhood("Guanabara");
    schoolAddress = addresses.save(schoolAddress);
    school.setAddressId(schoolAddress.getId());
    schools.save(school);

    carlos.setWaitToleranceMinutes(10);
    drivers.save(carlos);

    int expectedAge =
        PersonAges.ageOn(lucas.getBirthDate(), LocalDate.now(TripService.SERVICE_ZONE));

    String sendBody =
        mockMvc
            .perform(postJson(chainOf(requestToken), validBody()).with(as(carlosUser)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.driverWaitToleranceMinutes").value(10))
            .andExpect(jsonPath("$.items[0].dependentAge").value(expectedAge))
            .andExpect(jsonPath("$.items[0].schoolName").value("Escola Municipal"))
            .andExpect(jsonPath("$.items[0].schoolAddress.street").value("Avenida Brasil"))
            .andExpect(jsonPath("$.items[0].pickupNeighborhood").value("Cambuí"))
            .andExpect(jsonPath("$.items[0].pickupCityName").value("Campinas"))
            .andExpect(jsonPath("$.items[0].pickupStateUf").value("SP"))
            .andExpect(jsonPath("$.items[0].pickupAddress").value(nullValue()))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(sendBody).doesNotContain("Souza").doesNotContain("Rua A").doesNotContain("13015904");

    String proposalToken = objectMapper.readTree(sendBody).get("token").asText();

    String getBody =
        mockMvc
            .perform(get(PROPOSALS + "/" + proposalToken).with(as(carlosUser)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.driverWaitToleranceMinutes").value(10))
            .andExpect(jsonPath("$.items[0].dependentAge").value(expectedAge))
            .andExpect(jsonPath("$.items[0].schoolAddress.street").value("Avenida Brasil"))
            .andExpect(jsonPath("$.items[0].pickupAddress").value(nullValue()))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(getBody).doesNotContain("Rua A").doesNotContain("13015904");

    mockMvc
        .perform(get(chainOf(requestToken)).with(as(carlosUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].driverWaitToleranceMinutes").value(10))
        .andExpect(jsonPath("$[0].items[0].dependentAge").value(expectedAge))
        .andExpect(jsonPath("$[0].items[0].schoolAddress.street").value("Avenida Brasil"))
        .andExpect(jsonPath("$[0].items[0].pickupAddress").value(nullValue()));

    mockMvc
        .perform(post(PROPOSALS + "/" + proposalToken + "/withdraw").with(as(carlosUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.driverWaitToleranceMinutes").value(10))
        .andExpect(jsonPath("$.items[0].dependentAge").value(expectedAge))
        .andExpect(jsonPath("$.items[0].schoolAddress.street").value("Avenida Brasil"))
        .andExpect(jsonPath("$.items[0].pickupAddress").value(nullValue()));
  }

  @Test
  void sendsANewVersionThatSupersedesTheCurrentOne() throws Exception {
    proposalFixtures.sendProposal(carlos, requestToken, van, lucas);

    mockMvc
        .perform(postJson(chainOf(requestToken), validBody()).with(as(carlosUser)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.version").value(2));
    mockMvc
        .perform(get(chainOf(requestToken)).with(as(carlosUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[0].version").value(1))
        .andExpect(jsonPath("$[0].status").value("SUPERSEDED"))
        .andExpect(jsonPath("$[1].version").value(2))
        .andExpect(jsonPath("$[1].status").value("SENT"));
  }

  @Test
  void rejectsAnInvalidBodyWithoutSendingAProposal() throws Exception {
    for (Map<String, Object> invalid :
        List.of(
            validBodyWith("totalAmount", "0"),
            validBodyWith("totalAmount", "10.001"),
            validBodyWith("installments", 13),
            validBodyWith("installments", "dez"),
            validBodyWith("dueDay", 29),
            validBodyWith("validDays", 8),
            validBodyWith(
                "startsOn", LocalDate.now(TripService.SERVICE_ZONE).minusDays(1).toString()),
            validBodyWith("adjustmentPolicy", "SOMETIMES"),
            validBodyWith("vehicleToken", " "),
            validBodyWith("message", "a".repeat(1001)),
            validBodyWith("items", List.of()))) {
      mockMvc
          .perform(postJson(chainOf(requestToken), invalid).with(as(carlosUser)))
          .andExpect(status().isBadRequest());
    }
    mockMvc
        .perform(
            post(chainOf(requestToken))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"totalAmount\": ")
                .with(as(carlosUser)))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(post(chainOf(requestToken)).with(as(carlosUser)))
        .andExpect(status().isBadRequest());

    assertThat(proposalStatuses()).isEmpty();
    assertThat(requestStatus()).isEqualTo("OPEN");
  }

  @Test
  void acceptsTheLimitsOfTheBody() throws Exception {
    Map<String, Object> body = validBodyWith("installments", 12);
    body.put("dueDay", 28);
    body.put("validDays", 7);
    body.put("message", "a".repeat(1000));

    mockMvc
        .perform(postJson(chainOf(requestToken), body).with(as(carlosUser)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.installments").value(12))
        .andExpect(jsonPath("$.dueDay").value(28));
  }

  @Test
  void refusesItemsForAnotherSetOfDependents() throws Exception {
    DependentModel marina =
        fixtures.createDependentGoingEveryWeekday(ana, "Marina Souza", LocalDate.of(2018, 9, 1));

    mockMvc
        .perform(
            postJson(chainOf(requestToken), bodyFor(van.getToken(), lucas, marina))
                .with(as(carlosUser)))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("proposal.items.mismatch"))
        .andExpect(jsonPath("$.detail").value(message("proposal.items.mismatch")));
    assertThat(proposalStatuses()).isEmpty();
  }

  @Test
  void refusesALegTheRequestDidNotAskFor() throws Exception {
    Map<String, Object> item = new HashMap<>(proposalItemBody(lucas.getToken()));
    List<Object> slots = new ArrayList<>((List<?>) item.get("slots"));
    slots.add(
        Map.of(
            "weekday", "SATURDAY", "leg", "OUTBOUND", "shift", "MORNING", "pickupTime", "06:40"));
    item.put("slots", slots);

    mockMvc
        .perform(
            postJson(chainOf(requestToken), proposalBody(van.getToken(), List.of(item)))
                .with(as(carlosUser)))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.detail").value(message("proposal.slots.not_requested")));
    assertThat(proposalStatuses()).isEmpty();
    assertThat(requestStatus()).isEqualTo("OPEN");
  }

  @Test
  void refusesTheVehicleOfAnotherDriver() throws Exception {
    DriverModel joana = fixtures.createAvailableDriver("Joana", "joana@vanep.com", "39053344705");
    VehicleModel joanasVan = proposalFixtures.createVehicle(joana, "JOA2B34");

    mockMvc
        .perform(
            postJson(chainOf(requestToken), bodyFor(joanasVan.getToken(), lucas))
                .with(as(carlosUser)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.detail").value(message("proposal.vehicle.not_found")));
    assertThat(proposalStatuses()).isEmpty();
  }

  @Test
  void refusesAVanWithoutSchoolTransportCredentialsNamingWhatFailed() throws Exception {
    VehicleModel bare = new VehicleModel();
    bare.setDriver(carlos);
    bare.setPlate("BAR3E45");
    bare.setBrand("Fiat");
    bare.setModel("Ducato");
    bare.setManufactureYear(2021);
    bare.setColor("Prata");
    bare.setCapacity(12);
    VehicleModel undocumented = context.getBean(VehicleRepository.class).save(bare);

    mockMvc
        .perform(
            postJson(chainOf(requestToken), bodyFor(undocumented.getToken(), lucas))
                .with(as(carlosUser)))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("proposal.credentials.invalid"))
        .andExpect(jsonPath("$.detail").value(message("proposal.credentials.invalid")))
        .andExpect(
            jsonPath("$.failedCredentials")
                .value(
                    contains(
                        "VEHICLE_REGISTRATION",
                        "VEHICLE_INSPECTION",
                        "SCHOOL_VEHICLE_AUTHORIZATION")));
    assertThat(proposalStatuses()).isEmpty();
    assertThat(requestStatus()).isEqualTo("OPEN");
  }

  @Test
  void refusesADriverWithoutPersonalAddress() throws Exception {
    jdbc.update("update users set address_id = null where id = ?", carlosUser.getId());

    mockMvc
        .perform(postJson(chainOf(requestToken), validBody()).with(as(carlosUser)))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("proposal.driver_address_required"))
        .andExpect(jsonPath("$.detail").value(message("proposal.driver_address_required")));
    assertThat(proposalStatuses()).isEmpty();
    assertThat(requestStatus()).isEqualTo("OPEN");
  }

  @Test
  void sendsWhileTheInspectionAwaitsReviewAndListsItAsPending() throws Exception {
    credentials.sendForReview(van, VehicleDocumentType.VEHICLE_INSPECTION);

    mockMvc
        .perform(postJson(chainOf(requestToken), validBody()).with(as(carlosUser)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.awaitingCredentials").value(true))
        .andExpect(jsonPath("$.pendingCredentials.length()").value(1))
        .andExpect(jsonPath("$.pendingCredentials[0].requirement").value("VEHICLE_INSPECTION"))
        .andExpect(jsonPath("$.pendingCredentials[0].inReview").value(true));
    assertThat(proposalStatuses()).containsExactly("SENT");
    assertThat(requestStatus()).isEqualTo("ANSWERED");
    mockMvc
        .perform(get(REQUESTS).with(as(carlosUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].currentProposal.awaitingCredentials").value(true))
        .andExpect(
            jsonPath("$.content[0].currentProposal.pendingCredentials[0].requirement")
                .value("VEHICLE_INSPECTION"))
        .andExpect(
            jsonPath("$.content[0].currentProposal.pendingCredentials[0].inReview").value(true));
  }

  @Test
  void refusesAVanWhoseInspectionWasRejectedNamingOnlyTheInspection() throws Exception {
    jdbc.update(
        "update vehicle_document set status = 'REJECTED' where vehicle_id = ? and document_type ="
            + " 'VEHICLE_INSPECTION'",
        van.getId());

    mockMvc
        .perform(postJson(chainOf(requestToken), validBody()).with(as(carlosUser)))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("proposal.credentials.invalid"))
        .andExpect(jsonPath("$.failedCredentials").value(contains("VEHICLE_INSPECTION")));
    assertThat(proposalStatuses()).isEmpty();
    assertThat(requestStatus()).isEqualTo("OPEN");
  }

  @Test
  void refusesAnyVanWhenTheDriversCourseExpired() throws Exception {
    jdbc.update(
        "update driver_document set expires_at = ? where driver_id = ? and document_type ="
            + " 'SCHOOL_DRIVER_COURSE'",
        SchoolTransportCredentialService.today().minusDays(1),
        carlos.getId());

    mockMvc
        .perform(postJson(chainOf(requestToken), validBody()).with(as(carlosUser)))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.failedCredentials").value(contains("SCHOOL_DRIVER_COURSE")));
    assertThat(proposalStatuses()).isEmpty();
  }

  @Test
  void refusesAProposalForADeclinedRequest() throws Exception {
    mockMvc
        .perform(
            postJson(REQUESTS + "/" + requestToken + "/decline", Map.of("reason", "NO_SEATS"))
                .with(as(carlosUser)))
        .andExpect(status().isOk());

    mockMvc
        .perform(postJson(chainOf(requestToken), validBody()).with(as(carlosUser)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.detail").value(message("proposal.request.not_open")));
    assertThat(proposalStatuses()).isEmpty();
  }

  @Test
  void anotherDriversRequestAndProposalAreNotFound() throws Exception {
    String proposalToken = proposalFixtures.sendProposal(carlos, requestToken, van, lucas);
    DriverModel joana = fixtures.createAvailableDriver("Joana", "joana@vanep.com", "39053344705");
    UserModel joanaUser = joana.getUser();

    mockMvc
        .perform(
            postJson(
                    chainOf(requestToken),
                    bodyFor(proposalFixtures.createVehicle(joana, "JOA2B34").getToken(), lucas))
                .with(as(joanaUser)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.detail").value(message("service_request.not_found")));
    mockMvc
        .perform(get(chainOf(requestToken)).with(as(joanaUser)))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(get(PROPOSALS + "/" + proposalToken).with(as(joanaUser)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.detail").value(message("proposal.not_found")));
    mockMvc
        .perform(post(PROPOSALS + "/" + proposalToken + "/withdraw").with(as(joanaUser)))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(get(PROPOSALS + "/unknown").with(as(carlosUser)))
        .andExpect(status().isNotFound());
    assertThat(proposalStatuses()).containsExactly("SENT");
  }

  @Test
  void readsTheProposalWithTheDependentByFirstName() throws Exception {
    String proposalToken = proposalFixtures.sendProposal(carlos, requestToken, van, lucas);

    mockMvc
        .perform(get(PROPOSALS + "/" + proposalToken).with(as(carlosUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(proposalToken))
        .andExpect(jsonPath("$.status").value("SENT"))
        .andExpect(jsonPath("$.message").value("Saio às 6h20"))
        .andExpect(jsonPath("$.vehicle.token").value(van.getToken()))
        .andExpect(jsonPath("$.items[0].dependentName").doesNotExist())
        .andExpect(jsonPath("$.items[0].dependentFirstName").value("Lucas"))
        .andExpect(jsonPath("$.items[0].slots[0].weekday").value("MONDAY"))
        .andExpect(jsonPath("$.items[0].slots[0].leg").value("OUTBOUND"));
  }

  @Test
  void withdrawsTheCurrentVersionOnce() throws Exception {
    String proposalToken = proposalFixtures.sendProposal(carlos, requestToken, van, lucas);

    mockMvc
        .perform(post(PROPOSALS + "/" + proposalToken + "/withdraw").with(as(carlosUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("WITHDRAWN"));
    assertThat(requestStatus()).isEqualTo("OPEN");
    mockMvc
        .perform(post(PROPOSALS + "/" + proposalToken + "/withdraw").with(as(carlosUser)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.detail").value(message("proposal.not_current")));
    mockMvc
        .perform(postJson(chainOf(requestToken), validBody()).with(as(carlosUser)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.version").value(2));
  }

  @Test
  void keepsTheTermsOnceAnsweringTheAdjustmentForBothParties() throws Exception {
    String proposalToken = proposalFixtures.sendProposal(carlos, requestToken, van, lucas);
    String keep = PROPOSALS + "/" + proposalToken + "/keep";
    String validUntil = validUntilOf(proposalToken);

    mockMvc
        .perform(post(keep).with(as(carlosUser)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.detail").value(message("proposal.adjustment.none_pending")));
    mockMvc
        .perform(
            postJson(
                    "/api/clients/me/proposals/" + proposalToken + "/adjustments",
                    Map.of("field", "PRICE", "suggestion", Map.of("installmentAmount", 320.0)))
                .with(as(ana.getUser())))
        .andExpect(status().isCreated());
    mockMvc
        .perform(post(keep).with(as(carlosUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("SENT"))
        .andExpect(jsonPath("$.adjustments[0].answeredAt").isNotEmpty());
    mockMvc
        .perform(get("/api/clients/me/proposals/" + proposalToken).with(as(ana.getUser())))
        .andExpect(jsonPath("$.adjustments[0].answeredAt").isNotEmpty());
    mockMvc.perform(post(keep).with(as(carlosUser))).andExpect(status().isConflict());
    assertThat(validUntilOf(proposalToken)).isEqualTo(validUntil);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from notification where type = 'PROPOSAL_KEPT'", Integer.class))
        .isEqualTo(1);
  }

  @Test
  void keepingNearTheEndOfTheValidityLeavesADayToAnswer() throws Exception {
    String proposalToken = proposalFixtures.sendProposal(carlos, requestToken, van, lucas);
    askForAPriceAdjustment(proposalToken).andExpect(status().isCreated());
    setValidUntil(proposalToken, Instant.now().plus(Duration.ofHours(2)));

    Instant before = Instant.now();
    mockMvc
        .perform(post(PROPOSALS + "/" + proposalToken + "/keep").with(as(carlosUser)))
        .andExpect(status().isOk());

    assertThat(
            jdbc.queryForObject(
                    "select valid_until from proposal where token = ?",
                    Timestamp.class,
                    proposalToken)
                .toInstant())
        .isCloseTo(before.plus(Duration.ofHours(24)), within(1, ChronoUnit.MINUTES));
  }

  @Test
  void anExpiredProposalTakesNeitherAdjustmentsNorKeep() throws Exception {
    String proposalToken = proposalFixtures.sendProposal(carlos, requestToken, van, lucas);
    setValidUntil(proposalToken, Instant.now().minusSeconds(60));

    askForAPriceAdjustment(proposalToken)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.detail").value(message("proposal.expired")));
    mockMvc
        .perform(post(PROPOSALS + "/" + proposalToken + "/keep").with(as(carlosUser)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.detail").value(message("proposal.expired")));
  }

  private ResultActions askForAPriceAdjustment(String proposalToken) throws Exception {
    return mockMvc.perform(
        postJson(
                "/api/clients/me/proposals/" + proposalToken + "/adjustments",
                Map.of("field", "PRICE", "suggestion", Map.of("installmentAmount", 320.0)))
            .with(as(ana.getUser())));
  }

  private void setValidUntil(String proposalToken, Instant validUntil) {
    jdbc.update(
        "update proposal set valid_until = ? where token = ?",
        Timestamp.from(validUntil),
        proposalToken);
  }

  @Test
  void aProposalCannotBeEdited() throws Exception {
    String proposalToken = proposalFixtures.sendProposal(carlos, requestToken, van, lucas);
    Map<String, Object> body = validBody();

    mockMvc
        .perform(withJson(patch(PROPOSALS + "/" + proposalToken), body).with(as(carlosUser)))
        .andExpect(status().isMethodNotAllowed());
    mockMvc
        .perform(withJson(put(PROPOSALS + "/" + proposalToken), body).with(as(carlosUser)))
        .andExpect(status().isMethodNotAllowed());
    assertThat(proposalStatuses()).containsExactly("SENT");
  }

  private String chainOf(String token) {
    return REQUESTS + "/" + token + "/proposals";
  }

  private Map<String, Object> validBody() {
    return bodyFor(van.getToken(), lucas);
  }

  private Map<String, Object> validBodyWith(String field, Object value) {
    Map<String, Object> body = validBody();
    body.put(field, value);
    return body;
  }

  private Map<String, Object> bodyFor(String vehicleToken, DependentModel... offered) {
    return proposalBody(
        vehicleToken,
        List.of(offered).stream()
            .map(dependent -> proposalItemBody(dependent.getToken()))
            .toList());
  }

  private List<String> proposalStatuses() {
    return jdbc.queryForList("select status from proposal order by version", String.class);
  }

  private String validUntilOf(String proposalToken) {
    return jdbc.queryForObject(
        "select cast(valid_until as varchar) from proposal where token = ?",
        String.class,
        proposalToken);
  }

  private String requestStatus() {
    return jdbc.queryForObject(
        "select status from service_request where token = ?", String.class, requestToken);
  }

  private MockHttpServletRequestBuilder postJson(String path, Object body) throws Exception {
    return withJson(post(path), body);
  }

  private MockHttpServletRequestBuilder withJson(MockHttpServletRequestBuilder builder, Object body)
      throws Exception {
    return builder
        .contentType(MediaType.APPLICATION_JSON)
        .content(objectMapper.writeValueAsString(body));
  }

  private String message(String key) {
    return messages.getMessage(key, null, java.util.Locale.forLanguageTag("pt-BR"));
  }
}
