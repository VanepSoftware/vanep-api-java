package br.com.vanep.competingnegotiation.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientdriver.enums.LinkOrigin;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.competingnegotiation.handler.RetireCompetingNegotiationsJobHandler;
import br.com.vanep.contract.dto.ContractUpdateRequestDTO;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.enums.ContractViewer;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contract.service.ContractService;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.handler.GenerateContractPdfJobHandler;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.handler.PermanentJobFailureException;
import br.com.vanep.job.worker.JobWorker;
import br.com.vanep.proposal.controller.ProposalControllerFixtures;
import br.com.vanep.proposal.dto.ProposalAcceptRequestDTO;
import br.com.vanep.proposal.dto.ProposalCreateRequestDTO;
import br.com.vanep.proposal.dto.ProposalItemRequestDTO;
import br.com.vanep.proposal.event.ProposalEvent;
import br.com.vanep.proposal.service.ProposalService;
import br.com.vanep.schedule.dto.ScheduleSlotRequestDTO;
import br.com.vanep.schedule.model.ScheduleModel;
import br.com.vanep.schedule.model.ScheduleSlotModel;
import br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures;
import br.com.vanep.servicerequest.dto.ServiceRequestCreateRequestDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestDayRequestDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestItemRequestDTO;
import br.com.vanep.servicerequest.enums.ServiceRequestStatus;
import br.com.vanep.servicerequest.enums.ServiceRequestWithdrawalReason;
import br.com.vanep.servicerequest.event.ServiceRequestEvent;
import br.com.vanep.servicerequest.repository.ServiceRequestRepository;
import br.com.vanep.servicerequest.service.ServiceRequestService;
import br.com.vanep.shared.SqlStatementCounter;
import br.com.vanep.shared.enums.AdjustmentPolicy;
import br.com.vanep.shared.enums.CancellationPolicy;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.vehicle.model.VehicleModel;
import jakarta.persistence.EntityManagerFactory;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = {"vanep.worker.enabled=true", "vanep.signature.enabled=false"})
@ActiveProfiles("test")
@RecordApplicationEvents
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class CompetingNegotiationServiceTest {

  private static final LocalDate TERM_START = LocalDate.now().plusDays(15);
  private static final LocalDate TERM_END = TERM_START.plusMonths(8);

  @Autowired private ApplicationContext context;
  @Autowired private CompetingNegotiationService service;
  @Autowired private ContractService contractService;
  @Autowired private ContractRepository contracts;
  @Autowired private ContractDocumentRepository documents;
  @Autowired private ServiceRequestService requestService;
  @Autowired private ServiceRequestRepository requests;
  @Autowired private ProposalService proposalService;
  @Autowired private ClientDriverRepository links;
  @Autowired private GenerateContractPdfJobHandler pdfGenerator;
  @Autowired private JobWorker worker;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate transactions;
  @Autowired private ApplicationEvents applicationEvents;
  @Autowired private EntityManagerFactory entityManagerFactory;

  private ServiceRequestControllerFixtures fixtures;
  private ProposalControllerFixtures proposalFixtures;
  private ClientModel ana;
  private DependentModel pedro;
  private DependentModel clara;
  private DriverModel joao;
  private DriverModel carlos;
  private VehicleModel vanJoao;
  private VehicleModel vanCarlos;

  @BeforeEach
  void setUp() {
    fixtures = new ServiceRequestControllerFixtures(context);
    proposalFixtures = new ProposalControllerFixtures(context);
    proposalFixtures.publishContractTemplate();
    ana = fixtures.createReadyClient("Ana Souza", "ana@vanep.com", "11144477735");
    pedro = fixtures.createDependentGoingEveryWeekday(ana, "Pedro Souza", LocalDate.of(2016, 5, 4));
    clara = fixtures.createDependentGoingEveryWeekday(ana, "Clara Souza", LocalDate.of(2018, 8, 9));
    joao = fixtures.createAvailableDriver("Joao Silva", "joao@vanep.com", "52998224725");
    carlos = fixtures.createAvailableDriver("Carlos Lima", "carlos@vanep.com", "39053344705");
    vanJoao = proposalFixtures.createVehicle(joao, "VAN1A23");
    vanCarlos = proposalFixtures.createVehicle(carlos, "VAN2B34");
  }

  @Test
  void
      signingEnqueuesRetirementAndWithdrawsCompetingRequestsClosingSentProposalsWithoutDeclinedEvent() {
    String joaoRequest = sendRequest(joao, TERM_START, pedro, true, false);
    String carlosRequest = sendRequest(carlos, TERM_START, pedro, true, false);
    String carlosProposal =
        sendProposal(
            carlos, carlosRequest, vanCarlos, TERM_START, TERM_END, pedro, RouteLeg.OUTBOUND);

    DriverModel diego =
        fixtures.createAvailableDriver("Diego Reis", "diego@vanep.com", "98765432100");
    String siblingRequest = sendSiblingRequest(diego, TERM_START, pedro, clara);

    DriverModel eduardo =
        fixtures.createAvailableDriver("Eduardo Dias", "eduardo@vanep.com", "86288366757");
    String otherLegRequest = sendRequest(eduardo, TERM_START, pedro, false, true);

    DriverModel fabio =
        fixtures.createAvailableDriver("Fabio Rocha", "fabio@vanep.com", "74185296355");
    String laterTermRequest = sendRequest(fabio, TERM_END.plusDays(1), pedro, true, true);

    String joaoProposal =
        sendProposal(joao, joaoRequest, vanJoao, TERM_START, TERM_END, pedro, RouteLeg.OUTBOUND);
    String joaoContract = acceptAndSign(joaoProposal);

    assertThat(countJobs(JobType.RETIRE_COMPETING_NEGOTIATIONS)).isEqualTo(1);
    worker.runCycle();

    assertRequestStatus(
        carlosRequest,
        ServiceRequestStatus.WITHDRAWN,
        ServiceRequestWithdrawalReason.CONTRACTED_ELSEWHERE);
    assertThat(proposalStatus(carlosProposal)).isEqualTo("DECLINED");
    assertRequestStatus(
        siblingRequest,
        ServiceRequestStatus.WITHDRAWN,
        ServiceRequestWithdrawalReason.CONTRACTED_ELSEWHERE);
    assertRequestStatus(otherLegRequest, ServiceRequestStatus.OPEN, null);
    assertRequestStatus(laterTermRequest, ServiceRequestStatus.OPEN, null);

    assertThat(
            applicationEvents.stream(ServiceRequestEvent.RetiredForCompetingContract.class)
                .toList())
        .containsExactlyInAnyOrder(
            new ServiceRequestEvent.RetiredForCompetingContract(
                carlosRequest, carlos.getUser().getToken()),
            new ServiceRequestEvent.RetiredForCompetingContract(
                siblingRequest, diego.getUser().getToken()));
    assertThat(applicationEvents.stream(ProposalEvent.Declined.class).toList()).isEmpty();

    // Idempotent: running retirement again changes nothing and publishes no duplicate event.
    service.retireFor(joaoContract);
    assertThat(
            applicationEvents.stream(ServiceRequestEvent.RetiredForCompetingContract.class)
                .toList())
        .hasSize(2);
  }

  @Test
  void
      retiringCancelsCompetingAwaitingSignatureContractsAndEnqueuesProviderCancellationOnlyWhenSent() {
    String joaoRequest = sendRequest(joao, TERM_START, pedro, true, false);
    String carlosRequest = sendRequest(carlos, TERM_START, pedro, true, false);
    DriverModel diego =
        fixtures.createAvailableDriver("Diego Reis", "diego@vanep.com", "98765432100");
    VehicleModel vanDiego = proposalFixtures.createVehicle(diego, "VAN3C45");
    String diegoRequest = sendRequest(diego, TERM_START, pedro, true, false);

    String joaoProposal =
        sendProposal(joao, joaoRequest, vanJoao, TERM_START, TERM_END, pedro, RouteLeg.OUTBOUND);
    String carlosProposal =
        sendProposal(
            carlos, carlosRequest, vanCarlos, TERM_START, TERM_END, pedro, RouteLeg.OUTBOUND);
    String diegoProposal =
        sendProposal(diego, diegoRequest, vanDiego, TERM_START, TERM_END, pedro, RouteLeg.OUTBOUND);

    String carlosContract = acceptAndRender(carlosProposal);
    String diegoContract = acceptAndRender(diegoProposal);
    // Mark Carlos's document as already sent to the provider; Diego's was never sent.
    jdbc.update(
        """
        update contract_document
        set signature_send_job_token = 'send-job-1',
            signature_provider = 'AUTENTIQUE',
            signature_provider_document_id = 'prov-carlos',
            signature_sandbox = true,
            signature_client_signature_id = 'sig-c',
            signature_driver_signature_id = 'sig-d',
            signature_client_url = 'https://sign.example.com/c',
            signature_driver_url = 'https://sign.example.com/d',
            signature_sent_at = ?
        where contract_id = (select id from contract where token = ?)
        """,
        Instant.now(),
        carlosContract);

    // Also add a legacy competing contract without a contract_document.
    DriverModel eduardo =
        fixtures.createAvailableDriver("Eduardo Dias", "eduardo@vanep.com", "86288366757");
    String legacyContract =
        saveLegacyAwaitingContract(eduardo, TERM_START, TERM_END, pedro, RouteLeg.OUTBOUND);

    String joaoContract = acceptAndSign(joaoProposal);
    service.retireFor(joaoContract);

    assertThat(contractStatus(carlosContract)).isEqualTo(ContractStatus.CANCELLED);
    assertThat(cancelReasonOf(carlosContract)).isEqualTo(ContractCancelReason.CONTRACTED_ELSEWHERE);
    assertThat(contractStatus(diegoContract)).isEqualTo(ContractStatus.CANCELLED);
    assertThat(cancelReasonOf(diegoContract)).isEqualTo(ContractCancelReason.CONTRACTED_ELSEWHERE);
    assertThat(contractStatus(legacyContract)).isEqualTo(ContractStatus.CANCELLED);
    assertThat(countJobs(JobType.CANCEL_SIGNATURE_DOCUMENT)).isEqualTo(1);
    assertThat(applicationEvents.stream(ContractSignatureEvent.Cancelled.class).toList())
        .containsExactlyInAnyOrder(
            new ContractSignatureEvent.Cancelled(
                carlosContract, ContractCancelReason.CONTRACTED_ELSEWHERE, null),
            new ContractSignatureEvent.Cancelled(
                diegoContract, ContractCancelReason.CONTRACTED_ELSEWHERE, null));

    // Running again does not enqueue another cancellation or publish again.
    service.retireFor(joaoContract);
    assertThat(countJobs(JobType.CANCEL_SIGNATURE_DOCUMENT)).isEqualTo(1);
    assertThat(applicationEvents.stream(ContractSignatureEvent.Cancelled.class).toList())
        .hasSize(2);
  }

  @Test
  void
      retiringDoesNothingWhenWinningContractIsNoLongerSignedOrActiveAndLeavesNonAwaitingCompetitorsUnchanged() {
    String joaoRequest = sendRequest(joao, TERM_START, pedro, true, false);
    String carlosRequest = sendRequest(carlos, TERM_START, pedro, true, false);
    String joaoProposal =
        sendProposal(joao, joaoRequest, vanJoao, TERM_START, TERM_END, pedro, RouteLeg.OUTBOUND);
    String carlosProposal =
        sendProposal(
            carlos, carlosRequest, vanCarlos, TERM_START, TERM_END, pedro, RouteLeg.OUTBOUND);
    String joaoContract = acceptAndRender(joaoProposal);

    // Still AWAITING_SIGNATURES -> nothing retired.
    service.retireFor(joaoContract);
    assertRequestStatus(carlosRequest, ServiceRequestStatus.ANSWERED, null);

    // Cancelled winning contract -> nothing retired.
    contractService.update(
        joaoContract,
        new ContractUpdateRequestDTO(JsonNullable.of(ContractStatus.CANCELLED)),
        ContractViewer.ADMIN);
    service.retireFor(joaoContract);
    assertRequestStatus(carlosRequest, ServiceRequestStatus.ANSWERED, null);

    // A competing contract that already left AWAITING_SIGNATURES is untouched.
    String carlosContract = acceptAndSign(carlosProposal);
    DriverModel diego =
        fixtures.createAvailableDriver("Diego Reis", "diego@vanep.com", "98765432100");
    String alreadyCancelled =
        saveLegacyAwaitingContract(diego, TERM_START, TERM_END, pedro, RouteLeg.OUTBOUND);
    contractService.update(
        alreadyCancelled,
        new ContractUpdateRequestDTO(JsonNullable.of(ContractStatus.CANCELLED)),
        ContractViewer.ADMIN);

    service.retireFor(carlosContract);

    assertThat(contractStatus(carlosContract)).isEqualTo(ContractStatus.SIGNED);
    assertThat(contractStatus(alreadyCancelled)).isEqualTo(ContractStatus.CANCELLED);
    assertThat(applicationEvents.stream(ContractSignatureEvent.Cancelled.class).toList()).isEmpty();
  }

  @Test
  void candidateQueriesExecuteInOneStatementEachRegardlessOfCount() {
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    String joaoRequest = sendRequest(joao, TERM_START, pedro, true, false);
    String joaoProposal =
        sendProposal(joao, joaoRequest, vanJoao, TERM_START, TERM_END, pedro, RouteLeg.OUTBOUND);
    String joaoContractToken = acceptAndRender(joaoProposal);

    DriverModel d1 = fixtures.createAvailableDriver("Driver One", "d1@vanep.com", "98765432100");
    sendRequest(d1, TERM_START, pedro, true, false);
    saveLegacyAwaitingContract(d1, TERM_START, TERM_END, pedro, RouteLeg.OUTBOUND);

    ContractModel joaoContract = contracts.findByToken(joaoContractToken).orElseThrow();
    long reqWithOne = countCompetingRequestsQuery(counter, joaoContract);
    long conWithOne = countCompetingContractsQuery(counter, joaoContract);

    DriverModel d2 = fixtures.createAvailableDriver("Driver Two", "d2@vanep.com", "86288366757");
    DriverModel d3 = fixtures.createAvailableDriver("Driver Three", "d3@vanep.com", "74185296355");
    sendRequest(d2, TERM_START, pedro, true, false);
    sendRequest(d3, TERM_START, pedro, true, false);
    saveLegacyAwaitingContract(d2, TERM_START, TERM_END, pedro, RouteLeg.OUTBOUND);
    saveLegacyAwaitingContract(d3, TERM_START, TERM_END, pedro, RouteLeg.OUTBOUND);

    long reqWithThree = countCompetingRequestsQuery(counter, joaoContract);
    long conWithThree = countCompetingContractsQuery(counter, joaoContract);

    assertThat(reqWithOne).isEqualTo(1);
    assertThat(reqWithThree).isEqualTo(1);
    assertThat(conWithOne).isEqualTo(1);
    assertThat(conWithThree).isEqualTo(1);
  }

  @Test
  void rolledBackSigningLeavesNoCompetingRetirementJob() {
    String joaoRequest = sendRequest(joao, TERM_START, pedro, true, false);
    String joaoProposal =
        sendProposal(joao, joaoRequest, vanJoao, TERM_START, TERM_END, pedro, RouteLeg.OUTBOUND);
    String joaoContract = acceptAndRender(joaoProposal);

    transactions.executeWithoutResult(
        status -> {
          contractService.update(
              joaoContract,
              new ContractUpdateRequestDTO(JsonNullable.of(ContractStatus.SIGNED)),
              ContractViewer.ADMIN);
          status.setRollbackOnly();
        });

    assertThat(countJobs(JobType.RETIRE_COMPETING_NEGOTIATIONS)).isZero();
    assertThat(contractStatus(joaoContract)).isEqualTo(ContractStatus.AWAITING_SIGNATURES);
  }

  @Test
  void handlerDelegatesToServiceAndRejectsBlankContractToken() {
    RetireCompetingNegotiationsJobHandler handler =
        new RetireCompetingNegotiationsJobHandler(service);
    assertThat(handler.type()).isEqualTo(JobType.RETIRE_COMPETING_NEGOTIATIONS);
    assertThat(handler.payloadType())
        .isEqualTo(RetireCompetingNegotiationsJobHandler.Payload.class);
    assertThat(handler.transactional()).isFalse();
    assertThatThrownBy(
            () -> handler.perform(new RetireCompetingNegotiationsJobHandler.Payload(" ")))
        .isInstanceOf(PermanentJobFailureException.class);
  }

  private long countCompetingRequestsQuery(SqlStatementCounter counter, ContractModel signed) {
    return counter.countStatements(
        () ->
            transactions.execute(
                status -> {
                  status.setRollbackOnly();
                  requests
                      .findCompetingOpenRequests(
                          ServiceRequestStatus.OPEN_STATUSES,
                          signed.getClientDriver().getId(),
                          signed.getEndsOn(),
                          List.of(pedro.getId()))
                      .forEach(
                          request -> {
                            request.getClientDriver().getDriver().getUser().getToken();
                            request.getItems().forEach(item -> item.getDays().size());
                          });
                  return null;
                }));
  }

  private long countCompetingContractsQuery(SqlStatementCounter counter, ContractModel signed) {
    return counter.countStatements(
        () ->
            transactions.execute(
                status -> {
                  status.setRollbackOnly();
                  contracts
                      .findCompetingAwaitingSignatureContracts(
                          signed.getId(),
                          signed.getClientDriver().getId(),
                          signed.getStartsOn(),
                          signed.getEndsOn(),
                          List.of(pedro.getId()))
                      .forEach(
                          contract -> {
                            contract.getClientDriver().getDriver().getUser().getToken();
                            contract
                                .getItems()
                                .forEach(item -> item.getSchedule().getSlots().size());
                          });
                  return null;
                }));
  }

  private String sendRequest(
      DriverModel driver,
      LocalDate startDate,
      DependentModel dependent,
      boolean outbound,
      boolean ret) {
    return requestService
        .send(
            ana.getUser().getToken(),
            new ServiceRequestCreateRequestDTO(
                driver.getToken(),
                startDate,
                null,
                List.of(
                    new ServiceRequestItemRequestDTO(
                        dependent.getToken(),
                        List.of(
                            new ServiceRequestDayRequestDTO(DayOfWeek.MONDAY, outbound, ret))))))
        .token();
  }

  private String sendSiblingRequest(
      DriverModel driver, LocalDate startDate, DependentModel first, DependentModel second) {
    return requestService
        .send(
            ana.getUser().getToken(),
            new ServiceRequestCreateRequestDTO(
                driver.getToken(),
                startDate,
                null,
                List.of(
                    new ServiceRequestItemRequestDTO(
                        first.getToken(),
                        List.of(new ServiceRequestDayRequestDTO(DayOfWeek.MONDAY, true, false))),
                    new ServiceRequestItemRequestDTO(
                        second.getToken(),
                        List.of(new ServiceRequestDayRequestDTO(DayOfWeek.TUESDAY, true, true))))))
        .token();
  }

  private String sendProposal(
      DriverModel driver,
      String requestToken,
      VehicleModel van,
      LocalDate startsOn,
      LocalDate endsOn,
      DependentModel dependent,
      RouteLeg leg) {
    ScheduleSlotRequestDTO slot =
        new ScheduleSlotRequestDTO(
            DayOfWeek.MONDAY,
            leg,
            leg == RouteLeg.OUTBOUND ? OperationShift.MORNING : OperationShift.AFTERNOON,
            leg == RouteLeg.OUTBOUND ? LocalTime.of(6, 40) : LocalTime.of(12, 10));
    return proposalService
        .send(
            driver.getUser().getToken(),
            requestToken,
            new ProposalCreateRequestDTO(
                startsOn,
                endsOn,
                new BigDecimal("4200.00"),
                10,
                5,
                BigDecimal.ZERO,
                AdjustmentPolicy.NONE,
                CancellationPolicy.NOTICE_30_DAYS,
                van.getToken(),
                null,
                null,
                List.of(new ProposalItemRequestDTO(dependent.getToken(), List.of(slot)))))
        .token();
  }

  private String acceptAndRender(String proposalToken) {
    String contractToken =
        proposalService
            .accept(ana.getUser().getToken(), proposalToken, new ProposalAcceptRequestDTO(true))
            .contractToken();
    transactions.executeWithoutResult(
        status -> pdfGenerator.perform(new GenerateContractPdfJobHandler.Payload(contractToken)));
    return contractToken;
  }

  private String acceptAndSign(String proposalToken) {
    String contractToken = acceptAndRender(proposalToken);
    contractService.update(
        contractToken,
        new ContractUpdateRequestDTO(JsonNullable.of(ContractStatus.SIGNED)),
        ContractViewer.ADMIN);
    return contractToken;
  }

  private String saveLegacyAwaitingContract(
      DriverModel driver,
      LocalDate startsOn,
      LocalDate endsOn,
      DependentModel dependent,
      RouteLeg leg) {
    ClientDriverModel link =
        links
            .findByPair(ana.getId(), driver.getId())
            .orElseGet(
                () -> {
                  ClientDriverModel created = new ClientDriverModel();
                  created.setClient(ana);
                  created.setDriver(driver);
                  created.setOrigin(LinkOrigin.CLIENT_SEARCH);
                  return links.save(created);
                });
    ScheduleSlotModel slot = new ScheduleSlotModel();
    slot.setWeekday(DayOfWeek.MONDAY);
    slot.setLeg(leg);
    slot.setShift(OperationShift.MORNING);
    slot.setPickupTime(LocalTime.of(6, 40));
    ScheduleModel schedule = new ScheduleModel();
    schedule.addSlot(slot);

    ContractItemModel item = new ContractItemModel();
    item.setDependentId(dependent.getId());
    item.setSchoolId(dependent.getSchoolId());
    item.setPickupCityId(1L);
    item.setSnapshot(
        new ContractItemModel.Snapshot(
            ContractItemModel.Snapshot.CURRENT_VERSION,
            new ContractItemModel.Snapshot.Dependent(dependent.getName(), dependent.getBirthDate()),
            new ContractItemModel.Snapshot.School("Escola Municipal"),
            new ContractItemModel.Snapshot.Pickup("Campinas", "SP")));
    item.setPickupZipCode("13015904");
    item.setPickupStreet("Rua A");
    item.setPickupNumber("10");
    item.setSchedule(schedule);

    ContractModel contract = new ContractModel();
    contract.setClientDriver(link);
    contract.setStatus(ContractStatus.AWAITING_SIGNATURES);
    contract.setStartsOn(startsOn);
    contract.setEndsOn(endsOn);
    contract.setTotalAmount(new BigDecimal("4200.00"));
    contract.setInstallments(10);
    contract.setDueDay(5);
    contract.addItem(item);
    return contracts.save(contract).getToken();
  }

  private void assertRequestStatus(
      String requestToken,
      ServiceRequestStatus expectedStatus,
      ServiceRequestWithdrawalReason expectedReason) {
    assertThat(
            jdbc.queryForObject(
                "select status from service_request where token = ?", String.class, requestToken))
        .isEqualTo(expectedStatus.name());
    String reason =
        jdbc.queryForObject(
            "select withdrawal_reason from service_request where token = ?",
            String.class,
            requestToken);
    assertThat(reason).isEqualTo(expectedReason == null ? null : expectedReason.name());
  }

  private String proposalStatus(String proposalToken) {
    return jdbc.queryForObject(
        "select status from proposal where token = ?", String.class, proposalToken);
  }

  private ContractStatus contractStatus(String contractToken) {
    return ContractStatus.valueOf(
        jdbc.queryForObject(
            "select status from contract where token = ?", String.class, contractToken));
  }

  private ContractCancelReason cancelReasonOf(String contractToken) {
    return documents
        .findByContractId(contracts.findByToken(contractToken).orElseThrow().getId())
        .map(ContractDocumentModel::getCancelReason)
        .orElse(null);
  }

  private long countJobs(JobType type) {
    return jdbc.queryForObject("select count(*) from jobs where type = ?", Long.class, type.name());
  }
}
