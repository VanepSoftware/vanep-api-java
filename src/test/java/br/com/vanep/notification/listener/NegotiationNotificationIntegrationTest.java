package br.com.vanep.notification.listener;

import static br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.contract.dto.ContractUpdateRequestDTO;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.enums.ContractViewer;
import br.com.vanep.contract.service.ContractService;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.model.JobModel;
import br.com.vanep.job.repository.JobRepository;
import br.com.vanep.notification.enums.NotificationType;
import br.com.vanep.notification.model.NotificationModel;
import br.com.vanep.notification.repository.NotificationRepository;
import br.com.vanep.proposal.controller.ProposalControllerFixtures;
import br.com.vanep.proposal.dto.ProposalAcceptRequestDTO;
import br.com.vanep.proposal.dto.ProposalAdjustmentRequestDTO;
import br.com.vanep.proposal.dto.ProposalAdjustmentSuggestionDTO;
import br.com.vanep.proposal.enums.ProposalAdjustmentField;
import br.com.vanep.proposal.event.ProposalEvent;
import br.com.vanep.proposal.service.ProposalService;
import br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures;
import br.com.vanep.servicerequest.dto.ServiceRequestCreateRequestDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestDeclineRequestDTO;
import br.com.vanep.servicerequest.enums.ServiceRequestDeclineReason;
import br.com.vanep.servicerequest.repository.ServiceRequestRepository;
import br.com.vanep.servicerequest.service.ServiceRequestService;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.vehicle.model.VehicleModel;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.Ordered;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class NegotiationNotificationIntegrationTest {

  @Autowired private WebApplicationContext webContext;
  @Autowired private ApplicationContext context;
  @Autowired private ApplicationEventPublisher events;
  @Autowired private TransactionTemplate transactions;
  @Autowired private ServiceRequestService requestService;
  @Autowired private ProposalService proposalService;
  @Autowired private ContractService contractService;
  @Autowired private NotificationRepository notifications;
  @Autowired private JobRepository jobs;
  @Autowired private ServiceRequestRepository serviceRequests;

  private final AtomicLong notificationsBeforeRollback = new AtomicLong();

  private MockMvc mockMvc;
  private ServiceRequestControllerFixtures fixtures;
  private ProposalControllerFixtures proposalFixtures;
  private ClientModel maria;
  private DependentModel pedro;
  private DriverModel carlos;
  private VehicleModel carlosVan;
  private DriverModel outsider;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(webContext).apply(springSecurity()).build();
    fixtures = new ServiceRequestControllerFixtures(context);
    proposalFixtures = new ProposalControllerFixtures(context);
    proposalFixtures.publishContractTemplate();
    maria = fixtures.createReadyClient("Maria Oliveira", "maria@vanep.com", "11144477735");
    pedro = fixtures.createDependentGoingEveryWeekday(maria, "Pedro", LocalDate.of(2016, 5, 4));
    carlos = fixtures.createAvailableDriver("Carlos Souza", "carlos@vanep.com", "52998224725");
    carlosVan = proposalFixtures.createVehicle(carlos, "VAN1A23");
    outsider = fixtures.createAvailableDriver("Roberto Costa", "roberto@vanep.com", "39053344705");
  }

  @Test
  void sendingRequestStoresNotificationPushAndEmailInTheSameFlow() {
    String requestToken = fixtures.sendRequest(maria, carlos, pedro);

    assertThat(notifications.findAll())
        .singleElement()
        .satisfies(
            notice -> {
              assertThat(notice.getUserId()).isEqualTo(carlos.getUser().getId());
              assertThat(notice.getType()).isEqualTo(NotificationType.SERVICE_REQUEST_RECEIVED);
              assertThat(notice.getTitle()).isEqualTo("Novo pedido");
              assertThat(notice.getBody()).isEqualTo("Maria");
              assertThat(notice.getData())
                  .containsEntry("serviceRequestToken", requestToken)
                  .containsEntry(
                      "deeplink", "http://localhost:3000/deeplink/solicitacoes/" + requestToken);
            });
    assertThat(jobsOf(JobType.SEND_PUSH)).hasSize(1);
    assertThat(jobsOf(JobType.SEND_EMAIL)).hasSize(1);
  }

  @Test
  void failedRequestLeavesNeitherNotificationNorPushJob() {
    assertThatThrownBy(
            () ->
                requestService.send(
                    maria.getUser().getToken(),
                    new ServiceRequestCreateRequestDTO(
                        "missing-driver",
                        LocalDate.now(TripService.SERVICE_ZONE).plusDays(7),
                        null,
                        List.of())))
        .isInstanceOf(ApiProblemException.class);

    assertThat(notifications.count()).isZero();
    assertThat(jobs.count()).isZero();
  }

  @Test
  void rollbackAfterTheEventLeavesNeitherRequestNorNotificationNorPushJob() {
    assertThatThrownBy(
            () ->
                transactions.executeWithoutResult(
                    status -> {
                      fixtures.sendRequest(maria, carlos, pedro);
                      TransactionSynchronizationManager.registerSynchronization(
                          new TransactionSynchronization() {
                            @Override
                            public int getOrder() {
                              return Ordered.LOWEST_PRECEDENCE;
                            }

                            @Override
                            public void beforeCommit(boolean readOnly) {
                              notificationsBeforeRollback.set(notifications.count());
                              throw new IllegalStateException("Forced rollback");
                            }
                          });
                    }))
        .hasMessage("Forced rollback");

    assertThat(notificationsBeforeRollback).hasValue(1);
    assertThat(serviceRequests.count()).isZero();
    assertThat(notifications.count()).isZero();
    assertThat(jobs.count()).isZero();
  }

  @Test
  void decliningRequestNotifiesClientWithoutNoteAndKeepsEmail() {
    String requestToken = fixtures.sendRequest(maria, carlos, pedro);
    clearNotificationsAndJobs();

    requestService.decline(
        carlos.getUser().getToken(),
        requestToken,
        new ServiceRequestDeclineRequestDTO(
            ServiceRequestDeclineReason.OTHER, "Private refusal note"));

    assertThat(notifications.findAll())
        .singleElement()
        .satisfies(
            notice -> {
              assertThat(notice.getUserId()).isEqualTo(maria.getUser().getId());
              assertThat(notice.getType()).isEqualTo(NotificationType.SERVICE_REQUEST_DECLINED);
              assertThat(notice.getTitle()).isEqualTo("Pedido recusado");
              assertThat(notice.getBody())
                  .isEqualTo("Carlos Souza")
                  .doesNotContain("Private refusal note");
              assertThat(notice.getData())
                  .containsEntry(
                      "deeplink", "http://localhost:3000/deeplink/solicitacoes/" + requestToken);
            });
    assertThat(jobsOf(JobType.SEND_PUSH)).hasSize(1);
    assertThat(jobsOf(JobType.SEND_EMAIL)).hasSize(1);
  }

  @Test
  void requestingTwoAdjustmentsNotifiesDriverTwiceWithEachFieldAndNeverTheNote() {
    String requestToken = fixtures.sendRequest(maria, carlos, pedro);
    String proposalToken = proposalFixtures.sendProposal(carlos, requestToken, carlosVan, pedro);
    clearNotificationsAndJobs();

    proposalService.requestAdjustment(
        maria.getUser().getToken(),
        proposalToken,
        new ProposalAdjustmentRequestDTO(
            ProposalAdjustmentField.PRICE,
            ProposalAdjustmentSuggestionDTO.ofPrice(new BigDecimal("500.00")),
            "Private price note"));
    LocalDate startsOn = LocalDate.now(TripService.SERVICE_ZONE).plusDays(20);
    proposalService.requestAdjustment(
        maria.getUser().getToken(),
        proposalToken,
        new ProposalAdjustmentRequestDTO(
            ProposalAdjustmentField.PERIOD,
            ProposalAdjustmentSuggestionDTO.ofPeriod(startsOn, startsOn.plusMonths(5)),
            "Private period note"));

    List<NotificationModel> stored = notifications.findAll();
    assertThat(stored).hasSize(2);
    assertThat(stored)
        .extracting(
            NotificationModel::getUserId, NotificationModel::getType, NotificationModel::getBody)
        .containsExactly(
            org.assertj.core.groups.Tuple.tuple(
                carlos.getUser().getId(),
                NotificationType.PROPOSAL_ADJUSTMENT_REQUESTED,
                "Maria · Valor"),
            org.assertj.core.groups.Tuple.tuple(
                carlos.getUser().getId(),
                NotificationType.PROPOSAL_ADJUSTMENT_REQUESTED,
                "Maria · Período"));
    assertThat(stored)
        .allSatisfy(
            notice -> {
              assertThat(notice.getTitle()).isEqualTo("Ajuste pedido");
              assertThat(notice.getBody()).doesNotContain("Private");
              assertThat(notice.getData())
                  .containsEntry(
                      "deeplink", "http://localhost:3000/deeplink/propostas/" + proposalToken);
            });
  }

  @Test
  void withdrawingProposalNotifiesClientWithoutEmailAndNewVersionDoesNotSendWithdrawn() {
    String requestToken = fixtures.sendRequest(maria, carlos, pedro);
    String firstVersion = proposalFixtures.sendProposal(carlos, requestToken, carlosVan, pedro);
    clearNotificationsAndJobs();

    String secondVersion = proposalFixtures.sendProposal(carlos, requestToken, carlosVan, pedro);
    assertThat(notifications.findAll())
        .extracting(NotificationModel::getType)
        .containsExactly(NotificationType.PROPOSAL_RECEIVED);

    clearNotificationsAndJobs();
    proposalService.withdraw(carlos.getUser().getToken(), secondVersion);

    assertThat(notifications.findAll())
        .singleElement()
        .satisfies(
            notice -> {
              assertThat(notice.getUserId()).isEqualTo(maria.getUser().getId());
              assertThat(notice.getType()).isEqualTo(NotificationType.PROPOSAL_WITHDRAWN);
              assertThat(notice.getTitle()).isEqualTo("Proposta retirada");
              assertThat(notice.getBody()).isEqualTo("Carlos Souza");
              assertThat(notice.getData())
                  .containsEntry(
                      "deeplink", "http://localhost:3000/deeplink/propostas/" + secondVersion);
            });
    assertThat(jobsOf(JobType.SEND_PUSH)).hasSize(1);
    assertThat(jobsOf(JobType.SEND_EMAIL)).isEmpty();
    assertThat(firstVersion).isNotEqualTo(secondVersion);
  }

  @Test
  void unknownRecipientSkipsNotificationAndLetsTransactionCommit() {
    String requestToken = fixtures.sendRequest(maria, carlos, pedro);
    String proposalToken = proposalFixtures.sendProposal(carlos, requestToken, carlosVan, pedro);
    clearNotificationsAndJobs();

    transactions.executeWithoutResult(
        status ->
            events.publishEvent(new ProposalEvent.Withdrawn(proposalToken, "unknown-user-token")));

    assertThat(notifications.count()).isZero();
    assertThat(jobs.count()).isZero();
  }

  @Test
  void recipientsReadClosedItemsByTokenAndThirdPartiesAreRefused() throws Exception {
    String declinedRequest = fixtures.sendRequest(maria, carlos, pedro);
    requestService.decline(
        carlos.getUser().getToken(),
        declinedRequest,
        new ServiceRequestDeclineRequestDTO(ServiceRequestDeclineReason.NO_SEATS, null));

    mockMvc
        .perform(
            get("/api/clients/me/service-requests/{token}", declinedRequest)
                .with(as(maria.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("DECLINED"));
    mockMvc
        .perform(
            get("/api/drivers/me/service-requests/{token}", declinedRequest)
                .with(as(outsider.getUser())))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("service_request.not_found"));

    String withdrawnRequest = fixtures.sendRequest(maria, carlos, pedro);
    String withdrawnProposal =
        proposalFixtures.sendProposal(carlos, withdrawnRequest, carlosVan, pedro);
    proposalService.withdraw(carlos.getUser().getToken(), withdrawnProposal);
    requestService.withdraw(maria.getUser().getToken(), withdrawnRequest);

    mockMvc
        .perform(
            get("/api/clients/me/proposals/{token}", withdrawnProposal).with(as(maria.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("WITHDRAWN"))
        .andExpect(jsonPath("$.serviceRequestToken").value(withdrawnRequest));
    mockMvc
        .perform(
            get("/api/drivers/me/proposals/{token}", withdrawnProposal).with(as(carlos.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("WITHDRAWN"));
    mockMvc
        .perform(
            get("/api/drivers/me/proposals/{token}", withdrawnProposal)
                .with(as(outsider.getUser())))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(
            get("/api/drivers/me/service-requests/{token}", withdrawnRequest)
                .with(as(carlos.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("WITHDRAWN"));

    String acceptedRequest = fixtures.sendRequest(maria, carlos, pedro);
    String acceptedProposal =
        proposalFixtures.sendProposal(carlos, acceptedRequest, carlosVan, pedro);
    String contractToken =
        proposalService
            .accept(
                maria.getUser().getToken(),
                acceptedProposal,
                new ProposalAcceptRequestDTO(true),
                false)
            .contractToken();
    contractService.update(
        contractToken,
        new ContractUpdateRequestDTO(JsonNullable.of(ContractStatus.CANCELLED)),
        ContractViewer.ADMIN);

    mockMvc
        .perform(get("/api/contracts/{token}", contractToken).with(as(maria.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"));
    mockMvc
        .perform(get("/api/contracts/{token}", contractToken).with(as(carlos.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"));
    mockMvc
        .perform(get("/api/contracts/{token}", contractToken).with(as(outsider.getUser())))
        .andExpect(status().isForbidden());
  }

  private void clearNotificationsAndJobs() {
    notifications.deleteAll();
    jobs.deleteAll();
  }

  private List<JobModel> jobsOf(JobType type) {
    return jobs.findAll().stream().filter(job -> job.getType().equals(type.name())).toList();
  }
}
