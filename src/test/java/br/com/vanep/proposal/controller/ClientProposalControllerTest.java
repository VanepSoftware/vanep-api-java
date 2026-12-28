package br.com.vanep.proposal.controller;

import static br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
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
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.school.model.SchoolModel;
import br.com.vanep.school.repository.SchoolRepository;
import br.com.vanep.schooltransportcredential.SchoolTransportCredentialFixtures;
import br.com.vanep.schooltransportcredential.service.SchoolTransportCredentialService;
import br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures;
import br.com.vanep.shared.SqlStatementCounter;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.vehicle.model.VehicleModel;
import br.com.vanep.vehicledocument.enums.VehicleDocumentType;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManagerFactory;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class ClientProposalControllerTest {

  private static final Map<String, Object> CONSENT = Map.of("childDataConsent", true);
  private static final Map<String, Object> DECLINE = Map.of("reason", "PRICE_TOO_HIGH");

  private static final String REQUESTS = "/api/clients/me/service-requests";
  private static final String PROPOSALS = "/api/clients/me/proposals";
  private static final String DRIVER_REQUESTS = "/api/drivers/me/service-requests";

  private final ObjectMapper objectMapper = new ObjectMapper();

  @Autowired private WebApplicationContext context;
  @Autowired private MessageSource messages;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private AddressRepository addresses;
  @Autowired private SchoolRepository schools;
  @Autowired private DependentRepository dependents;
  @Autowired private DriverRepository drivers;
  @Autowired private EntityManagerFactory entityManagerFactory;

  private MockMvc mockMvc;
  private ServiceRequestControllerFixtures fixtures;
  private ProposalControllerFixtures proposalFixtures;
  private ClientModel ana;
  private UserModel anaUser;
  private DriverModel carlos;
  private DependentModel lucas;
  private VehicleModel van;
  private String requestToken;
  private String proposalToken;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    fixtures = new ServiceRequestControllerFixtures(context);
    proposalFixtures = new ProposalControllerFixtures(context);
    ana = fixtures.createReadyClient("Ana Souza", "ana@vanep.com", "11144477735");
    anaUser = ana.getUser();
    carlos = fixtures.createAvailableDriver("Carlos Lima", "carlos@vanep.com", "52998224725");
    lucas = fixtures.createDependentGoingEveryWeekday(ana, "Lucas Souza", LocalDate.of(2016, 5, 4));
    van = proposalFixtures.createVehicle(carlos, "VAN1A23");
    requestToken = fixtures.sendRequest(ana, carlos, lucas);
    proposalToken = proposalFixtures.sendProposal(carlos, requestToken, van, lucas);
    proposalFixtures.publishContractTemplate();
  }

  @Test
  void acceptingRequiresTheParentalConsent() throws Exception {
    for (String body :
        List.of("{}", "{\"childDataConsent\": false}", "{\"childDataConsent\": null}")) {
      mockMvc
          .perform(
              post(proposal() + "/accept")
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(body)
                  .with(as(anaUser)))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.detail").value(message("proposal.accept.consent_required")))
          .andExpect(jsonPath("$.field").value("childDataConsent"));
    }
    mockMvc
        .perform(post(proposal() + "/accept").with(as(anaUser)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("proposal.accept.consent_required"))
        .andExpect(jsonPath("$.detail").value(message("proposal.accept.consent_required")));
    mockMvc
        .perform(
            post(proposal() + "/accept")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"childDataConsent\": \"sim\"}")
                .with(as(anaUser)))
        .andExpect(status().isBadRequest());
    assertThat(proposalStatuses()).containsExactly("SENT");
    assertThat(requestStatus()).isEqualTo("ANSWERED");
    assertThat(jdbc.queryForObject("select count(*) from contract", Integer.class)).isZero();
  }

  @Test
  void acceptingRequiresTheClientsPersonalAddressAfterTheConsent() throws Exception {
    jdbc.update("update users set address_id = null where id = ?", anaUser.getId());

    mockMvc
        .perform(post(proposal() + "/accept").with(as(anaUser)))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("proposal.accept.consent_required"));
    mockMvc
        .perform(postJson(proposal() + "/accept", CONSENT).with(as(anaUser)))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("proposal.accept.client_address_required"))
        .andExpect(jsonPath("$.detail").value(message("proposal.accept.client_address_required")));
    assertThat(proposalStatuses()).containsExactly("SENT");
    assertThat(requestStatus()).isEqualTo("ANSWERED");
    assertThat(jdbc.queryForObject("select count(*) from contract", Integer.class)).isZero();
  }

  @Test
  void acceptingAfterTheVansInspectionExpiredWaitsForTheDriver() throws Exception {
    jdbc.update(
        "update vehicle_document set expires_at = ? where vehicle_id = ? and document_type ="
            + " 'VEHICLE_INSPECTION'",
        SchoolTransportCredentialService.today().minusDays(1),
        van.getId());

    mockMvc
        .perform(postJson(proposal() + "/accept", CONSENT).with(as(anaUser)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("proposal.accept.driver_pending"))
        .andExpect(jsonPath("$.detail").value(message("proposal.accept.driver_pending")));
    assertThat(proposalStatuses()).containsExactly("SENT");
    assertThat(requestStatus()).isEqualTo("ANSWERED");
  }

  @Test
  void theClientSeesTheAcceptHeldBackWithoutWhichCredential() throws Exception {
    new SchoolTransportCredentialFixtures(context)
        .sendForReview(van, VehicleDocumentType.VEHICLE_INSPECTION);

    mockMvc
        .perform(get(proposal()).with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.awaitingCredentials").value(true))
        .andExpect(jsonPath("$.pendingCredentials").doesNotExist());
    mockMvc
        .perform(get(REQUESTS).with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].currentProposal.awaitingCredentials").value(true))
        .andExpect(jsonPath("$.content[0].currentProposal.pendingCredentials").doesNotExist());
  }

  @Test
  void theAcceptGoesThroughOnceTheReviewApprovesTheInspection() throws Exception {
    SchoolTransportCredentialFixtures credentials = new SchoolTransportCredentialFixtures(context);
    credentials.sendForReview(van, VehicleDocumentType.VEHICLE_INSPECTION);
    mockMvc
        .perform(postJson(proposal() + "/accept", CONSENT).with(as(anaUser)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("proposal.accept.driver_pending"));

    jdbc.update(
        "update vehicle_document set status = 'APPROVED' where vehicle_id = ? and document_type ="
            + " 'VEHICLE_INSPECTION'",
        van.getId());

    mockMvc
        .perform(postJson(proposal() + "/accept", CONSENT).with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"));
  }

  @Test
  void acceptingAfterTheDriverClearedTheirAddressIsStale() throws Exception {
    jdbc.update("update users set address_id = null where id = ?", carlos.getUser().getId());

    mockMvc
        .perform(postJson(proposal() + "/accept", CONSENT).with(as(anaUser)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("proposal.accept.stale"))
        .andExpect(jsonPath("$.detail").value(message("proposal.accept.stale")));
    assertThat(proposalStatuses()).containsExactly("SENT");
    assertThat(requestStatus()).isEqualTo("ANSWERED");
  }

  @Test
  void acceptingAfterTheValidityIsRefusedWithItsCode() throws Exception {
    jdbc.update(
        "update proposal set valid_until = ?", Timestamp.from(Instant.now().minusSeconds(60)));

    mockMvc
        .perform(postJson(proposal() + "/accept", CONSENT).with(as(anaUser)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("proposal.expired"))
        .andExpect(jsonPath("$.detail").value(message("proposal.expired")));
    assertThat(proposalStatuses()).containsExactly("SENT");
    assertThat(requestStatus()).isEqualTo("ANSWERED");
  }

  @Test
  void requiresAuthentication() throws Exception {
    mockMvc.perform(get(chainOf(requestToken))).andExpect(status().isUnauthorized());
    mockMvc.perform(get(proposal())).andExpect(status().isUnauthorized());
    mockMvc.perform(postJson(proposal() + "/accept", CONSENT)).andExpect(status().isUnauthorized());
    mockMvc.perform(post(proposal() + "/decline")).andExpect(status().isUnauthorized());
    mockMvc
        .perform(postJson(proposal() + "/adjustments", priceAdjustment()))
        .andExpect(status().isUnauthorized());
    assertThat(proposalStatuses()).containsExactly("SENT");
  }

  @Test
  void aDriverCannotUseTheClientSurface() throws Exception {
    UserModel driver = carlos.getUser();

    mockMvc
        .perform(get(chainOf(requestToken)).with(as(driver)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.detail").value(message("user.type.forbidden")));
    mockMvc.perform(get(proposal()).with(as(driver))).andExpect(status().isForbidden());
    mockMvc
        .perform(postJson(proposal() + "/accept", CONSENT).with(as(driver)))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(postJson(proposal() + "/decline", DECLINE).with(as(driver)))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(postJson(proposal() + "/adjustments", priceAdjustment()).with(as(driver)))
        .andExpect(status().isForbidden());
    assertThat(proposalStatuses()).containsExactly("SENT");
    assertThat(adjustmentCount()).isZero();
  }

  @Test
  void anotherClientsProposalIsNotFound() throws Exception {
    UserModel bruno =
        fixtures.createReadyClient("Bruno", "bruno@vanep.com", "12345678909").getUser();

    mockMvc
        .perform(get(chainOf(requestToken)).with(as(bruno)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.detail").value(message("service_request.not_found")));
    mockMvc
        .perform(get(proposal()).with(as(bruno)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.detail").value(message("proposal.not_found")));
    mockMvc
        .perform(postJson(proposal() + "/accept", CONSENT).with(as(bruno)))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(postJson(proposal() + "/decline", DECLINE).with(as(bruno)))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(postJson(proposal() + "/adjustments", priceAdjustment()).with(as(bruno)))
        .andExpect(status().isNotFound());
    mockMvc.perform(get(PROPOSALS + "/unknown").with(as(anaUser))).andExpect(status().isNotFound());
    assertThat(proposalStatuses()).containsExactly("SENT");
    assertThat(adjustmentCount()).isZero();
  }

  @Test
  void readsTheProposalWithTheDependentsFullName() throws Exception {
    mockMvc
        .perform(get(proposal()).with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(proposalToken))
        .andExpect(jsonPath("$.status").value("SENT"))
        .andExpect(jsonPath("$.vehicle").value(nullValue()))
        .andExpect(jsonPath("$.totalAmount").value(4200.0))
        .andExpect(jsonPath("$.installments").value(10))
        .andExpect(jsonPath("$.installmentAmount").value(420.0))
        .andExpect(jsonPath("$.lastInstallmentAmount").value(420.0))
        .andExpect(jsonPath("$.items[0].dependentToken").value(lucas.getToken()))
        .andExpect(jsonPath("$.items[0].dependentName").value("Lucas Souza"))
        .andExpect(jsonPath("$.items[0].dependentFirstName").value("Lucas"));
  }

  @Test
  void listsTheChainOldestFirstAndRefusesToAcceptASupersededVersion() throws Exception {
    String second = proposalFixtures.sendProposal(carlos, requestToken, van, lucas);

    mockMvc
        .perform(get(chainOf(requestToken)).with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[0].token").value(proposalToken))
        .andExpect(jsonPath("$[0].status").value("SUPERSEDED"))
        .andExpect(jsonPath("$[1].token").value(second))
        .andExpect(jsonPath("$[1].status").value("SENT"));
    mockMvc
        .perform(postJson(proposal() + "/accept", CONSENT).with(as(anaUser)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.detail").value(message("proposal.not_current")));
    assertThat(proposalStatuses()).containsExactly("SUPERSEDED", "SENT");
  }

  @Test
  void bothRequestListsFollowTheCurrentProposalThroughAdjustmentNewVersionAndAccept()
      throws Exception {
    UserModel driver = carlos.getUser();
    mockMvc
        .perform(get(REQUESTS).with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].status").value("ANSWERED"))
        .andExpect(jsonPath("$.content[0].currentProposal.token").value(proposalToken))
        .andExpect(jsonPath("$.content[0].currentProposal.version").value(1))
        .andExpect(jsonPath("$.content[0].currentProposal.status").value("SENT"))
        .andExpect(jsonPath("$.content[0].currentProposal.installmentAmount").value(420.0))
        .andExpect(jsonPath("$.content[0].currentProposal.lastInstallmentAmount").value(420.0))
        .andExpect(jsonPath("$.content[0].currentProposal.validUntil").isNotEmpty())
        .andExpect(
            jsonPath("$.content[0].currentProposal.startsOn")
                .value(ProposalControllerFixtures.startsOn().toString()))
        .andExpect(jsonPath("$.content[0].currentProposal.pendingAdjustments").isEmpty());

    mockMvc
        .perform(postJson(proposal() + "/adjustments", priceAdjustment()).with(as(anaUser)))
        .andExpect(status().isCreated());
    mockMvc
        .perform(get(REQUESTS).with(as(anaUser)))
        .andExpect(
            jsonPath(
                    "$.content[0].currentProposal.pendingAdjustments[0].suggestion.installmentAmount")
                .value(320.0));
    mockMvc
        .perform(get(DRIVER_REQUESTS).with(as(driver)))
        .andExpect(jsonPath("$.content[0].currentProposal.token").value(proposalToken))
        .andExpect(
            jsonPath(
                    "$.content[0].currentProposal.pendingAdjustments[0].suggestion.installmentAmount")
                .value(320.0));

    String second = proposalFixtures.sendProposal(carlos, requestToken, van, lucas);
    mockMvc
        .perform(get(DRIVER_REQUESTS + "/" + requestToken).with(as(driver)))
        .andExpect(jsonPath("$.currentProposal.token").value(second))
        .andExpect(jsonPath("$.currentProposal.version").value(2))
        .andExpect(jsonPath("$.currentProposal.pendingAdjustments").isEmpty());

    mockMvc
        .perform(postJson(PROPOSALS + "/" + second + "/accept", CONSENT).with(as(anaUser)))
        .andExpect(status().isOk());
    mockMvc
        .perform(get(REQUESTS).param("status", "CONVERTED").with(as(anaUser)))
        .andExpect(jsonPath("$.content[0].currentProposal.token").value(second))
        .andExpect(jsonPath("$.content[0].currentProposal.status").value("ACCEPTED"));
  }

  @Test
  void aWithdrawnProposalLeavesTheReopenedRequestWithoutACurrentOne() throws Exception {
    mockMvc
        .perform(
            post("/api/drivers/me/proposals/" + proposalToken + "/withdraw")
                .with(as(carlos.getUser())))
        .andExpect(status().isOk());

    mockMvc
        .perform(get(REQUESTS + "/" + requestToken).with(as(anaUser)))
        .andExpect(jsonPath("$.status").value("OPEN"))
        .andExpect(jsonPath("$.currentProposal").value(nullValue()));
  }

  @Test
  void acceptsTheCurrentVersionAndGeneratesTheContractAwaitingSignatures() throws Exception {
    String sent =
        mockMvc
            .perform(get(proposal()).with(as(anaUser)))
            .andReturn()
            .getResponse()
            .getContentAsString();

    mockMvc
        .perform(postJson(proposal() + "/accept", CONSENT).with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"))
        .andExpect(jsonPath("$.acceptedAt").isNotEmpty())
        .andExpect(jsonPath("$.contractToken").isNotEmpty());

    assertThat(requestStatus()).isEqualTo("CONVERTED");
    assertThat(
            jdbc.queryForObject(
                "select status || '|' || (vehicle_id = ?) from contract",
                String.class,
                van.getId()))
        .isEqualTo("AWAITING_SIGNATURES|TRUE");
    assertThat(jdbc.queryForObject("select count(*) from contract_item", Integer.class))
        .isEqualTo(1);
    assertThat(jdbc.queryForObject("select count(*) from contract_document", Integer.class))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "select count(*) from proposal where resulting_contract_id is not null",
                Integer.class))
        .isEqualTo(1);
    assertThat(jdbc.queryForObject("select status from client_driver", String.class))
        .isEqualTo("PENDING");
    String accepted =
        mockMvc
            .perform(get(proposal()).with(as(anaUser)))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(termsOf(accepted)).isEqualTo(termsOf(sent));
    mockMvc
        .perform(postJson(proposal() + "/accept", CONSENT).with(as(anaUser)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.detail").value(message("proposal.not_current")));
  }

  @Test
  void theRequestListTellsAContractAwaitingSignaturesFromOneCancelledElsewhere() throws Exception {
    mockMvc
        .perform(postJson(proposal() + "/accept", CONSENT).with(as(anaUser)))
        .andExpect(status().isOk());
    String contractToken = jdbc.queryForObject("select token from contract", String.class);

    mockMvc
        .perform(
            get("/api/clients/me/service-requests")
                .param("status", "CONVERTED")
                .param("awaitingSignature", "true")
                .with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].currentProposal.contract.token").value(contractToken))
        .andExpect(
            jsonPath("$.content[0].currentProposal.contract.status").value("AWAITING_SIGNATURES"))
        .andExpect(
            jsonPath("$.content[0].currentProposal.contract.cancelReason").value(nullValue()));
    mockMvc
        .perform(
            get("/api/clients/me/service-requests")
                .param("status", "CONVERTED")
                .param("awaitingSignature", "false")
                .with(as(anaUser)))
        .andExpect(jsonPath("$.totalElements").value(0));

    jdbc.update("update contract set status = 'CANCELLED'");
    jdbc.update("update contract_document set cancel_reason = 'CONTRACTED_ELSEWHERE'");

    mockMvc
        .perform(
            get("/api/clients/me/service-requests")
                .param("status", "CONVERTED")
                .param("awaitingSignature", "true")
                .with(as(anaUser)))
        .andExpect(jsonPath("$.totalElements").value(0));
    mockMvc
        .perform(
            get("/api/clients/me/service-requests")
                .param("status", "CONVERTED")
                .param("awaitingSignature", "false")
                .with(as(anaUser)))
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].currentProposal.contract.status").value("CANCELLED"))
        .andExpect(
            jsonPath("$.content[0].currentProposal.contract.cancelReason")
                .value("CONTRACTED_ELSEWHERE"));
    mockMvc
        .perform(
            get("/api/clients/me/service-requests").param("status", "CONVERTED").with(as(anaUser)))
        .andExpect(jsonPath("$.totalElements").value(1));
  }

  @Test
  void readsTheContractOfOneOrThreeAcceptedProposalsInTheSameNumberOfStatements() throws Exception {
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    mockMvc
        .perform(postJson(proposal() + "/accept", CONSENT).with(as(anaUser)))
        .andExpect(status().isOk());
    long awaitingWithOne = counter.countStatements(() -> listConverted("true", 1));
    long allWithOne = counter.countStatements(() -> listConverted(null, 1));

    acceptAnotherDriversProposal("Bruna Reis", "bruna@vanep.com", "39053344705", "VAN2B34");
    acceptAnotherDriversProposal("Diego Melo", "diego@vanep.com", "86288366757", "VAN3C45");
    long awaitingWithThree = counter.countStatements(() -> listConverted("true", 3));
    long allWithThree = counter.countStatements(() -> listConverted(null, 3));

    assertThat(awaitingWithThree).isEqualTo(awaitingWithOne);
    assertThat(allWithThree).isEqualTo(allWithOne);
  }

  @Test
  void declinesWithAReasonAndAMessageThatBothPartiesSee() throws Exception {
    mockMvc
        .perform(
            postJson(
                    proposal() + "/decline",
                    Map.of("reason", "PRICE_TOO_HIGH", "note", " Até 300 cabe "))
                .with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("DECLINED"))
        .andExpect(jsonPath("$.declineReason").value("PRICE_TOO_HIGH"))
        .andExpect(jsonPath("$.declineNote").value("Até 300 cabe"));
    assertThat(requestStatus()).isEqualTo("WITHDRAWN");
    mockMvc
        .perform(get("/api/drivers/me/proposals/" + proposalToken).with(as(carlos.getUser())))
        .andExpect(jsonPath("$.declineReason").value("PRICE_TOO_HIGH"))
        .andExpect(jsonPath("$.declineNote").value("Até 300 cabe"));
  }

  @Test
  void declinesWithoutAMessage() throws Exception {
    mockMvc
        .perform(
            postJson(proposal() + "/decline", Map.of("reason", "OTHER", "note", " "))
                .with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.declineReason").value("OTHER"))
        .andExpect(jsonPath("$.declineNote").value(nullValue()));
  }

  @Test
  void rejectsAnInvalidDeclineBodyWithoutChangingTheProposal() throws Exception {
    for (Map<String, ?> invalid :
        List.of(
            Map.of("note", "Sem motivo"),
            Map.of("reason", "NO_SEATS"),
            Map.of("reason", "OTHER", "note", "a".repeat(501)))) {
      mockMvc
          .perform(postJson(proposal() + "/decline", invalid).with(as(anaUser)))
          .andExpect(status().isBadRequest());
    }
    mockMvc
        .perform(post(proposal() + "/decline").with(as(anaUser)))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(
            post(proposal() + "/decline")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\": ")
                .with(as(anaUser)))
        .andExpect(status().isBadRequest());
    assertThat(proposalStatuses()).containsExactly("SENT");
    assertThat(requestStatus()).isEqualTo("ANSWERED");
  }

  @Test
  void asksForAnAdjustmentThatBothPartiesSee() throws Exception {
    mockMvc
        .perform(postJson(proposal() + "/adjustments", priceAdjustment()).with(as(anaUser)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.status").value("SENT"))
        .andExpect(jsonPath("$.adjustments.length()").value(1))
        .andExpect(jsonPath("$.adjustments[0].field").value("PRICE"))
        .andExpect(jsonPath("$.adjustments[0].suggestion.length()").value(1))
        .andExpect(jsonPath("$.adjustments[0].suggestion.installmentAmount").value(320.0));
    mockMvc
        .perform(get("/api/drivers/me/proposals/" + proposalToken).with(as(carlos.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.adjustments[0].field").value("PRICE"))
        .andExpect(jsonPath("$.adjustments[0].suggestion.installmentAmount").value(320.0));
  }

  @Test
  void bothPartiesReadBackEverySuggestionInTheShapeItWasSent() throws Exception {
    String startsOn = ProposalControllerFixtures.startsOn().plusMonths(1).toString();
    String endsOn = ProposalControllerFixtures.endsOn().toString();
    Map<String, Object> week =
        Map.of(
            "students",
            List.of(
                Map.of(
                    "dependentToken",
                    lucas.getToken(),
                    "slots",
                    List.of(
                        Map.of(
                            "weekday", "MONDAY",
                            "leg", "OUTBOUND",
                            "shift", "MORNING",
                            "pickupTime", "06:40:00")))));
    Map<String, Map<String, Object>> suggestions = new LinkedHashMap<>();
    suggestions.put("INSTALLMENTS", Map.of("installments", 8));
    suggestions.put("PERIOD", Map.of("startsOn", startsOn, "endsOn", endsOn));
    suggestions.put("SCHEDULE", week);

    for (Map.Entry<String, Map<String, Object>> suggestion : suggestions.entrySet()) {
      mockMvc
          .perform(
              postJson(
                      proposal() + "/adjustments",
                      Map.of("field", suggestion.getKey(), "suggestion", suggestion.getValue()))
                  .with(as(anaUser)))
          .andExpect(status().isCreated());
    }
    mockMvc
        .perform(
            postJson(proposal() + "/adjustments", Map.of("field", "OTHER", "note", "Tem vaga?"))
                .with(as(anaUser)))
        .andExpect(status().isCreated());

    for (MockHttpServletRequestBuilder read :
        List.of(
            get(proposal()).with(as(anaUser)),
            get("/api/drivers/me/proposals/" + proposalToken).with(as(carlos.getUser())))) {
      mockMvc
          .perform(read)
          .andExpect(status().isOk())
          .andExpect(
              jsonPath("$.adjustments[0].suggestion", equalTo(suggestions.get("INSTALLMENTS"))))
          .andExpect(jsonPath("$.adjustments[1].suggestion", equalTo(suggestions.get("PERIOD"))))
          .andExpect(jsonPath("$.adjustments[2].suggestion", equalTo(week)))
          .andExpect(jsonPath("$.adjustments[3].suggestion").value(nullValue()))
          .andExpect(jsonPath("$.adjustments[3].note").value("Tem vaga?"));
    }
  }

  @Test
  void rejectsAnInvalidAdjustmentWithoutSavingIt() throws Exception {
    Map<String, Object> withoutField = new HashMap<>(priceAdjustment());
    withoutField.remove("field");
    for (Map<String, ?> invalid :
        List.of(
            withoutField,
            Map.of("field", "COLOR", "note", "Outra cor"),
            suggesting("PRICE", Map.of("installmentAmount", 0)),
            suggesting("PRICE", Map.of("installmentAmount", 320.005)),
            suggesting("PRICE", Map.of("installmentAmount", 123456789)),
            suggesting("PRICE", Map.of("installmentAmount", "caro")),
            suggesting("PRICE", "320,00"),
            suggesting("PRICE", List.of(320)),
            suggesting("INSTALLMENTS", Map.of("installments", 0)),
            suggesting("INSTALLMENTS", Map.of("installments", 13)),
            suggesting("PERIOD", Map.of("startsOn", "2020-02-01", "endsOn", "2020-11-30")),
            suggesting("PERIOD", Map.of("startsOn", "01/02/2027", "endsOn", "30/11/2027")),
            suggesting("SCHEDULE", Map.of("students", List.of())),
            suggesting(
                "SCHEDULE",
                Map.of("students", List.of(Map.of("dependentToken", "x", "slots", List.of())))),
            Map.of("field", "OTHER", "note", "a".repeat(501)))) {
      mockMvc
          .perform(postJson(proposal() + "/adjustments", invalid).with(as(anaUser)))
          .andExpect(status().isBadRequest());
    }
    mockMvc
        .perform(post(proposal() + "/adjustments").with(as(anaUser)))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(
            postJson(proposal() + "/adjustments", Map.of("field", "PRICE", "note", " "))
                .with(as(anaUser)))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.detail").value(message("proposal.adjustment.suggestion.required")));
    mockMvc
        .perform(
            postJson(proposal() + "/adjustments", suggesting("PRICE", Map.of("installments", 10)))
                .with(as(anaUser)))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.detail").value(message("proposal.adjustment.suggestion.mismatch")));
    assertThat(adjustmentCount()).isZero();
  }

  @Test
  void anAnsweredProposalTakesNoOtherAnswer() throws Exception {
    mockMvc
        .perform(postJson(proposal() + "/decline", DECLINE).with(as(anaUser)))
        .andExpect(status().isOk());

    mockMvc
        .perform(postJson(proposal() + "/accept", CONSENT).with(as(anaUser)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.detail").value(message("proposal.not_current")));
    mockMvc
        .perform(postJson(proposal() + "/decline", DECLINE).with(as(anaUser)))
        .andExpect(status().isConflict());
    mockMvc
        .perform(postJson(proposal() + "/adjustments", priceAdjustment()).with(as(anaUser)))
        .andExpect(status().isConflict());
    assertThat(proposalStatuses()).containsExactly("DECLINED");
    assertThat(adjustmentCount()).isZero();
  }

  @Test
  void aProposalCannotBeEdited() throws Exception {
    mockMvc
        .perform(withJson(patch(proposal()), Map.of("totalAmount", "1.00")).with(as(anaUser)))
        .andExpect(status().isMethodNotAllowed());
    mockMvc
        .perform(withJson(put(proposal()), Map.of("totalAmount", "1.00")).with(as(anaUser)))
        .andExpect(status().isMethodNotAllowed());
    assertThat(proposalStatuses()).containsExactly("SENT");
  }

  @Test
  void returnsSchoolPickupAddressAndWaitToleranceWithoutDependentAgeAcrossClientRoutes()
      throws Exception {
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

    carlos.setWaitToleranceMinutes(null);
    drivers.save(carlos);

    mockMvc
        .perform(get(proposal()).with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.driverWaitToleranceMinutes").value(nullValue()))
        .andExpect(jsonPath("$.items[0].dependentAge").value(nullValue()))
        .andExpect(jsonPath("$.items[0].schoolName").value("Escola Municipal"))
        .andExpect(jsonPath("$.items[0].schoolAddress.street").value("Avenida Brasil"))
        .andExpect(jsonPath("$.items[0].pickupNeighborhood").value("Cambuí"))
        .andExpect(jsonPath("$.items[0].pickupCityName").value("Campinas"))
        .andExpect(jsonPath("$.items[0].pickupStateUf").value("SP"))
        .andExpect(jsonPath("$.items[0].pickupAddress.street").value("Rua A"));

    carlos.setWaitToleranceMinutes(10);
    drivers.save(carlos);

    mockMvc
        .perform(get(chainOf(requestToken)).with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].driverWaitToleranceMinutes").value(10))
        .andExpect(jsonPath("$[0].items[0].dependentAge").value(nullValue()))
        .andExpect(jsonPath("$[0].items[0].schoolAddress.street").value("Avenida Brasil"))
        .andExpect(jsonPath("$[0].items[0].pickupAddress.street").value("Rua A"));

    mockMvc
        .perform(postJson(proposal() + "/adjustments", priceAdjustment()).with(as(anaUser)))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.driverWaitToleranceMinutes").value(10))
        .andExpect(jsonPath("$.items[0].dependentAge").value(nullValue()))
        .andExpect(jsonPath("$.items[0].pickupAddress.street").value("Rua A"));

    mockMvc
        .perform(postJson(proposal() + "/accept", CONSENT).with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.driverWaitToleranceMinutes").value(10))
        .andExpect(jsonPath("$.items[0].dependentAge").value(nullValue()))
        .andExpect(jsonPath("$.items[0].schoolAddress.street").value("Avenida Brasil"))
        .andExpect(jsonPath("$.items[0].pickupAddress.street").value("Rua A"));
  }

  @Test
  void dependentWithoutAddressReturnsNullPickupAddressAndDeclineIncludesNewFields()
      throws Exception {
    lucas.setAddressId(null);
    dependents.save(lucas);
    carlos.setWaitToleranceMinutes(5);
    drivers.save(carlos);

    mockMvc
        .perform(get(proposal()).with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.driverWaitToleranceMinutes").value(5))
        .andExpect(jsonPath("$.items[0].pickupAddress").value(nullValue()))
        .andExpect(jsonPath("$.items[0].pickupNeighborhood").value("Cambuí"))
        .andExpect(jsonPath("$.items[0].pickupCityName").value("Campinas"))
        .andExpect(jsonPath("$.items[0].pickupStateUf").value("SP"));

    mockMvc
        .perform(postJson(proposal() + "/decline", DECLINE).with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.driverWaitToleranceMinutes").value(5))
        .andExpect(jsonPath("$.items[0].pickupAddress").value(nullValue()))
        .andExpect(jsonPath("$.items[0].dependentAge").value(nullValue()));
  }

  private void acceptAnotherDriversProposal(
      String name, String email, String document, String plate) throws Exception {
    DriverModel driver = fixtures.createAvailableDriver(name, email, document);
    VehicleModel vehicle = proposalFixtures.createVehicle(driver, plate);
    String request = fixtures.sendRequest(ana, driver, lucas);
    String offer = proposalFixtures.sendProposal(driver, request, vehicle, lucas);
    mockMvc
        .perform(postJson(PROPOSALS + "/" + offer + "/accept", CONSENT).with(as(anaUser)))
        .andExpect(status().isOk());
  }

  private void listConverted(String awaitingSignature, int expected) {
    MockHttpServletRequestBuilder list =
        get(REQUESTS).param("status", "CONVERTED").with(as(anaUser));
    if (awaitingSignature != null) {
      list.param("awaitingSignature", awaitingSignature);
    }
    try {
      mockMvc
          .perform(list)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.content.length()").value(expected))
          .andExpect(jsonPath("$.content[*].currentProposal.contract.token").isNotEmpty());
    } catch (Exception failure) {
      throw new IllegalStateException(failure);
    }
  }

  private String chainOf(String token) {
    return REQUESTS + "/" + token + "/proposals";
  }

  private String proposal() {
    return PROPOSALS + "/" + proposalToken;
  }

  private Map<String, Object> priceAdjustment() {
    return Map.of("field", "PRICE", "suggestion", Map.of("installmentAmount", 320.0));
  }

  private Map<String, Object> suggesting(String field, Object suggestion) {
    return Map.of("field", field, "suggestion", suggestion);
  }

  private Map<String, Object> termsOf(String json) throws Exception {
    Map<String, Object> proposal = objectMapper.readValue(json, new TypeReference<>() {});
    proposal.keySet().removeAll(List.of("status", "acceptedAt", "contractToken", "updatedAt"));
    return proposal;
  }

  private List<String> proposalStatuses() {
    return jdbc.queryForList("select status from proposal order by version", String.class);
  }

  private int adjustmentCount() {
    return jdbc.queryForObject("select count(*) from proposal_adjustment", Integer.class);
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
