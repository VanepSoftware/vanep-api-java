package br.com.vanep.notification.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.competingnegotiation.service.CompetingNegotiationService;
import br.com.vanep.contract.dto.ContractUpdateRequestDTO;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.service.ContractService;
import br.com.vanep.contract.service.ContractTermService;
import br.com.vanep.contractdocument.handler.GenerateContractPdfJobHandler;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.model.JobModel;
import br.com.vanep.job.repository.JobRepository;
import br.com.vanep.job.service.JobService;
import br.com.vanep.notification.enums.NotificationType;
import br.com.vanep.notification.model.NotificationModel;
import br.com.vanep.notification.repository.NotificationRepository;
import br.com.vanep.proposal.controller.ProposalControllerFixtures;
import br.com.vanep.proposal.dto.ProposalAcceptRequestDTO;
import br.com.vanep.proposal.dto.ProposalCreateRequestDTO;
import br.com.vanep.proposal.dto.ProposalDeclineRequestDTO;
import br.com.vanep.proposal.dto.ProposalItemRequestDTO;
import br.com.vanep.proposal.service.ProposalService;
import br.com.vanep.schedule.dto.ScheduleSlotRequestDTO;
import br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures;
import br.com.vanep.servicerequest.dto.ServiceRequestCreateRequestDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestDayRequestDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestItemRequestDTO;
import br.com.vanep.servicerequest.enums.ServiceRequestStatus;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import br.com.vanep.servicerequest.repository.ServiceRequestRepository;
import br.com.vanep.servicerequest.service.ServiceRequestService;
import br.com.vanep.shared.enums.AdjustmentPolicy;
import br.com.vanep.shared.enums.CancellationPolicy;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.vehicle.model.VehicleModel;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class ContractActivationNotificationTest {

  private static final LocalDate TERM_START = LocalDate.now(TripService.SERVICE_ZONE).plusDays(15);
  private static final LocalDate TERM_END = TERM_START.plusMonths(8);

  @Autowired private ApplicationContext context;
  @Autowired private ServiceRequestService requestService;
  @Autowired private ServiceRequestRepository requests;
  @Autowired private ProposalService proposalService;
  @Autowired private ContractService contractService;
  @Autowired private ContractTermService termService;
  @Autowired private CompetingNegotiationService retirementService;
  @Autowired private GenerateContractPdfJobHandler pdfGenerator;
  @Autowired private TransactionTemplate transactions;
  @Autowired private NotificationRepository notifications;
  @Autowired private JobRepository jobs;
  @Autowired private JobService jobService;

  private ServiceRequestControllerFixtures fixtures;
  private ProposalControllerFixtures proposalFixtures;
  private ClientModel ana;
  private DependentModel pedro;
  private DependentModel clara;
  private DriverModel carlos;
  private VehicleModel carlosVan;
  private DriverModel roberto;
  private VehicleModel robertoVan;

  @BeforeEach
  void setUp() {
    fixtures = new ServiceRequestControllerFixtures(context);
    proposalFixtures = new ProposalControllerFixtures(context);
    proposalFixtures.publishContractTemplate();
    ana = fixtures.createReadyClient("Ana Silva", "ana@vanep.com", "11144477735");
    pedro = fixtures.createDependentGoingEveryWeekday(ana, "Pedro Silva", LocalDate.of(2016, 5, 4));
    clara = fixtures.createDependentGoingEveryWeekday(ana, "Clara Silva", LocalDate.of(2018, 8, 9));
    carlos = fixtures.createAvailableDriver("Carlos Pereira", "carlos@vanep.com", "52998224725");
    carlosVan = proposalFixtures.createVehicle(carlos, "VAN1A23");
    roberto = fixtures.createAvailableDriver("Roberto Costa", "roberto@vanep.com", "39053344705");
    robertoVan = proposalFixtures.createVehicle(roberto, "VAN2B34");
  }

  @Test
  void retiredRequestNotifiesOnlyItsDriverWithoutNamingWinningDriverAndSendsNoEmail() {
    String carlosRequest = sendRequest(carlos, pedro, TERM_START);
    String robertoRequest = sendRequest(roberto, pedro, TERM_START);
    String winningContract = acceptProposal(roberto, robertoVan, robertoRequest, pedro);
    signContract(winningContract);
    clearNotificationsAndJobs();

    retirementService.retireFor(winningContract);

    List<NotificationModel> stored = notifications.findAll();
    assertThat(stored)
        .singleElement()
        .satisfies(
            notice -> {
              assertThat(notice.getUserId()).isEqualTo(carlos.getUser().getId());
              assertThat(notice.getType()).isEqualTo(NotificationType.SERVICE_REQUEST_WITHDRAWN);
              assertThat(notice.getTitle()).isEqualTo("Solicitação encerrada");
              assertThat(notice.getBody())
                  .isEqualTo("A família de Ana Silva contratou outro motorista.")
                  .doesNotContain("Roberto");
              assertThat(notice.getData())
                  .containsEntry("serviceRequestToken", carlosRequest)
                  .containsEntry(
                      "deeplink", "http://localhost:3000/deeplink/solicitacoes/" + carlosRequest);
            });
    assertThat(jobs.findAll())
        .extracting(job -> job.findJobType().orElseThrow())
        .containsExactly(JobType.SEND_PUSH);
  }

  @Test
  void manualClientWithdrawAndProposalDeclineDoNotSendServiceRequestWithdrawn() {
    String withdrawnByClient = sendRequest(carlos, pedro, TERM_START);
    String declinedProposalRequest = sendRequest(roberto, pedro, TERM_START);
    String proposalToken = sendProposal(roberto, robertoVan, declinedProposalRequest, pedro);
    clearNotificationsAndJobs();

    requestService.withdraw(ana.getUser().getToken(), withdrawnByClient);
    proposalService.decline(
        ana.getUser().getToken(), proposalToken, new ProposalDeclineRequestDTO("Outro horário"));

    ServiceRequestModel withdrawn = requests.findByToken(withdrawnByClient).orElseThrow();
    assertThat(withdrawn.getStatus()).isEqualTo(ServiceRequestStatus.WITHDRAWN);
    assertThat(withdrawn.getWithdrawalReason()).isNull();
    assertThat(notifications.findAll())
        .extracting(NotificationModel::getUserId, NotificationModel::getType)
        .containsExactly(tuple(roberto.getUser().getId(), NotificationType.PROPOSAL_DECLINED));
  }

  @Test
  void competingContractCancelledNotifiesOnlyItsDriverByPushAndEmail() {
    String carlosRequest = sendRequest(carlos, pedro, TERM_START);
    String robertoRequest = sendRequest(roberto, pedro, TERM_START);
    String competingContract = acceptProposal(carlos, carlosVan, carlosRequest, pedro);
    String winningContract = acceptProposal(roberto, robertoVan, robertoRequest, pedro);
    signContract(winningContract);
    clearNotificationsAndJobs();

    retirementService.retireFor(winningContract);

    assertThat(notifications.findAll())
        .singleElement()
        .satisfies(
            notice -> {
              assertThat(notice.getUserId()).isEqualTo(carlos.getUser().getId());
              assertThat(notice.getType()).isEqualTo(NotificationType.CONTRACT_CANCELLED);
              assertThat(notice.getBody())
                  .contains("a família contratou outro motorista")
                  .doesNotContain("Roberto");
              assertThat(notice.getData())
                  .containsEntry("contractToken", competingContract)
                  .containsEntry(
                      "deeplink", "http://localhost:3000/deeplink/contratos/" + competingContract);
            });
    List<JobModel> queued = jobs.findAll();
    assertThat(queued)
        .extracting(job -> job.findJobType().orElseThrow())
        .containsExactlyInAnyOrder(JobType.SEND_PUSH, JobType.SEND_EMAIL);
    JobModel emailJob =
        queued.stream()
            .filter(job -> job.findJobType().equals(java.util.Optional.of(JobType.SEND_EMAIL)))
            .findFirst()
            .orElseThrow();
    assertThat(emailJob.getPayload()).containsEntry("to", "carlos@vanep.com");
  }

  @Test
  void contractStartedOnStartDateStoresBothNotificationsAtOnceAndSchedulesPushForSixAm() {
    LocalDate startDate = LocalDate.now(TripService.SERVICE_ZONE).plusDays(1);
    String requestToken = sendRequestForTwoDependents(carlos, startDate);
    String contractToken =
        acceptProposalForTwoDependents(carlos, carlosVan, requestToken, startDate);
    signContract(contractToken);
    clearNotificationsAndJobs();

    int activated = termService.activateDue(startDate, 50);

    assertThat(activated).isEqualTo(1);
    assertThat(notifications.findAll())
        .extracting(
            NotificationModel::getUserId,
            NotificationModel::getType,
            NotificationModel::getTitle,
            NotificationModel::getBody)
        .containsExactlyInAnyOrder(
            tuple(
                ana.getUser().getId(),
                NotificationType.CONTRACT_STARTED,
                "Início do transporte",
                "O transporte de Pedro e Clara com Carlos Pereira tem início hoje."),
            tuple(
                carlos.getUser().getId(),
                NotificationType.CONTRACT_STARTED,
                "Início do transporte",
                "O transporte de Pedro e Clara (Ana Silva) tem início hoje."));
    assertThat(notifications.findAll())
        .allSatisfy(
            notice ->
                assertThat(notice.getData())
                    .containsEntry("contractToken", contractToken)
                    .containsEntry(
                        "deeplink", "http://localhost:3000/deeplink/contratos/" + contractToken));

    Instant expectedSixAm =
        startDate.atTime(LocalTime.of(6, 0)).atZone(TripService.SERVICE_ZONE).toInstant();
    List<JobModel> queued = jobs.findAll();
    assertThat(queued).hasSize(2);
    assertThat(queued)
        .allSatisfy(
            job -> {
              assertThat(job.findJobType()).contains(JobType.SEND_PUSH);
              assertThat(job.getRunAt()).isEqualTo(expectedSixAm);
            });
    // Before 06:00 of startDate, the worker must not claim these scheduled push jobs yet.
    assertThat(jobService.claimDueJobs("test-worker", 20)).isEmpty();
  }

  @Test
  void lateActivationAndAdminActivationDoNotSendContractStarted() {
    LocalDate today = LocalDate.now(TripService.SERVICE_ZONE);
    String requestForLate = sendRequest(carlos, pedro, today.plusDays(1));
    String lateContract =
        acceptProposal(carlos, carlosVan, requestForLate, pedro, today.plusDays(1));
    signContract(lateContract);

    String requestForAdmin = sendRequest(roberto, clara, today);
    String adminContract = acceptProposal(roberto, robertoVan, requestForAdmin, clara, today);
    signContract(adminContract);
    clearNotificationsAndJobs();

    contractService.update(
        adminContract, new ContractUpdateRequestDTO(JsonNullable.of(ContractStatus.ACTIVE)), false);
    assertThat(termService.activateDue(today.plusDays(3), 50)).isEqualTo(1);

    assertThat(notifications.findAll()).isEmpty();
    assertThat(jobs.findAll()).isEmpty();
  }

  private void clearNotificationsAndJobs() {
    notifications.deleteAll();
    jobs.deleteAll();
  }

  private void signContract(String contractToken) {
    transactions.executeWithoutResult(
        status -> pdfGenerator.perform(new GenerateContractPdfJobHandler.Payload(contractToken)));
    contractService.update(
        contractToken, new ContractUpdateRequestDTO(JsonNullable.of(ContractStatus.SIGNED)), false);
  }

  private String sendRequest(DriverModel driver, DependentModel dependent, LocalDate desiredStart) {
    return requestService
        .send(
            ana.getUser().getToken(),
            new ServiceRequestCreateRequestDTO(
                driver.getToken(),
                desiredStart,
                null,
                List.of(
                    new ServiceRequestItemRequestDTO(
                        dependent.getToken(),
                        List.of(new ServiceRequestDayRequestDTO(DayOfWeek.MONDAY, true, false))))))
        .token();
  }

  private String sendRequestForTwoDependents(DriverModel driver, LocalDate desiredStart) {
    return requestService
        .send(
            ana.getUser().getToken(),
            new ServiceRequestCreateRequestDTO(
                driver.getToken(),
                desiredStart,
                null,
                List.of(
                    new ServiceRequestItemRequestDTO(
                        pedro.getToken(),
                        List.of(new ServiceRequestDayRequestDTO(DayOfWeek.MONDAY, true, false))),
                    new ServiceRequestItemRequestDTO(
                        clara.getToken(),
                        List.of(new ServiceRequestDayRequestDTO(DayOfWeek.MONDAY, true, false))))))
        .token();
  }

  private String sendProposal(
      DriverModel driver, VehicleModel van, String requestToken, DependentModel dependent) {
    return sendProposal(driver, van, requestToken, dependent, TERM_START);
  }

  private String sendProposal(
      DriverModel driver,
      VehicleModel van,
      String requestToken,
      DependentModel dependent,
      LocalDate startsOn) {
    return proposalService
        .send(
            driver.getUser().getToken(),
            requestToken,
            new ProposalCreateRequestDTO(
                startsOn,
                startsOn.plusMonths(6),
                new BigDecimal("3600.00"),
                6,
                5,
                BigDecimal.ZERO,
                AdjustmentPolicy.NONE,
                CancellationPolicy.NOTICE_30_DAYS,
                van.getToken(),
                3,
                null,
                List.of(
                    new ProposalItemRequestDTO(
                        dependent.getToken(),
                        List.of(
                            new ScheduleSlotRequestDTO(
                                DayOfWeek.MONDAY,
                                RouteLeg.OUTBOUND,
                                OperationShift.MORNING,
                                LocalTime.of(6, 40)))))))
        .token();
  }

  private String acceptProposal(
      DriverModel driver, VehicleModel van, String requestToken, DependentModel dependent) {
    return acceptProposal(driver, van, requestToken, dependent, TERM_START);
  }

  private String acceptProposal(
      DriverModel driver,
      VehicleModel van,
      String requestToken,
      DependentModel dependent,
      LocalDate startsOn) {
    String proposalToken = sendProposal(driver, van, requestToken, dependent, startsOn);
    return proposalService
        .accept(ana.getUser().getToken(), proposalToken, new ProposalAcceptRequestDTO(true))
        .contractToken();
  }

  private String acceptProposalForTwoDependents(
      DriverModel driver, VehicleModel van, String requestToken, LocalDate startsOn) {
    String proposalToken =
        proposalService
            .send(
                driver.getUser().getToken(),
                requestToken,
                new ProposalCreateRequestDTO(
                    startsOn,
                    startsOn.plusMonths(6),
                    new BigDecimal("3600.00"),
                    6,
                    5,
                    BigDecimal.ZERO,
                    AdjustmentPolicy.NONE,
                    CancellationPolicy.NOTICE_30_DAYS,
                    van.getToken(),
                    3,
                    null,
                    List.of(
                        new ProposalItemRequestDTO(
                            pedro.getToken(),
                            List.of(
                                new ScheduleSlotRequestDTO(
                                    DayOfWeek.MONDAY,
                                    RouteLeg.OUTBOUND,
                                    OperationShift.MORNING,
                                    LocalTime.of(6, 40)))),
                        new ProposalItemRequestDTO(
                            clara.getToken(),
                            List.of(
                                new ScheduleSlotRequestDTO(
                                    DayOfWeek.MONDAY,
                                    RouteLeg.OUTBOUND,
                                    OperationShift.MORNING,
                                    LocalTime.of(6, 40)))))))
            .token();
    return proposalService
        .accept(ana.getUser().getToken(), proposalToken, new ProposalAcceptRequestDTO(true))
        .contractToken();
  }
}
