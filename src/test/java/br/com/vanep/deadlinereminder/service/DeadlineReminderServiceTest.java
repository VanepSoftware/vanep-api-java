package br.com.vanep.deadlinereminder.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.model.TermsSnapshotFixtures;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractdocument.service.SignatureDeadlinePolicy;
import br.com.vanep.deadlinereminder.enums.DeadlineKind;
import br.com.vanep.deadlinereminder.event.DeadlineApproachingEvent;
import br.com.vanep.deadlinereminder.handler.RemindDeadlineJobHandler;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.service.JobService;
import br.com.vanep.notification.enums.NotificationType;
import br.com.vanep.proposal.enums.ProposalStatus;
import br.com.vanep.proposal.model.ProposalModel;
import br.com.vanep.proposal.repository.ProposalAdjustmentRepository;
import br.com.vanep.proposal.repository.ProposalRepository;
import br.com.vanep.servicerequest.enums.ServiceRequestStatus;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import br.com.vanep.servicerequest.repository.ServiceRequestRepository;
import br.com.vanep.user.model.UserModel;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

@ExtendWith(MockitoExtension.class)
class DeadlineReminderServiceTest {

  private static final Instant NOW = Instant.parse("2026-12-28T13:00:00Z");

  @Mock private JobService jobs;
  @Mock private ServiceRequestRepository serviceRequests;
  @Mock private ProposalRepository proposals;
  @Mock private ProposalAdjustmentRepository adjustments;
  @Mock private ContractRepository contracts;
  @Mock private ContractDocumentRepository contractDocuments;
  @Mock private ApplicationEventPublisher events;

  private DeadlineReminderService service;
  private ClientDriverModel link;

  @BeforeEach
  void setUp() {
    service = serviceAt(NOW);
    UserModel maria = new UserModel();
    maria.setId(1L);
    maria.setToken("maria-uid");
    maria.setName("Maria Oliveira");
    UserModel carlos = new UserModel();
    carlos.setId(2L);
    carlos.setToken("carlos-uid");
    carlos.setName("Carlos Souza Legal");
    ClientModel client = new ClientModel();
    client.setUser(maria);
    DriverModel driver = new DriverModel();
    driver.setUser(carlos);
    driver.setDisplayName("Carlos Souza");
    link = new ClientDriverModel();
    link.setClient(client);
    link.setDriver(driver);
  }

  private DeadlineReminderService serviceAt(Instant now) {
    return serviceWith(now, Duration.ofHours(24));
  }

  private DeadlineReminderService serviceWith(Instant now, Duration leadTime) {
    return new DeadlineReminderService(
        jobs,
        serviceRequests,
        proposals,
        adjustments,
        contracts,
        contractDocuments,
        new SignatureDeadlinePolicy(Duration.ofHours(48)),
        events,
        Clock.fixed(now, ZoneOffset.UTC),
        leadTime);
  }

  @Test
  void refusesALeadTimeThatIsZeroOrNegative() {
    for (Duration invalid : List.of(Duration.ZERO, Duration.ofHours(-1))) {
      assertThatThrownBy(() -> serviceWith(NOW, invalid))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("vanep.deadline-reminder.lead-time");
    }
  }

  @Test
  void scheduleEnqueuesJobAtDeadlineMinusLeadTime() {
    Instant deadline = NOW.plus(Duration.ofHours(72));

    service.schedule(DeadlineKind.SERVICE_REQUEST, "req-1", deadline);

    verify(jobs)
        .enqueue(
            JobType.REMIND_DEADLINE,
            new RemindDeadlineJobHandler.Payload(DeadlineKind.SERVICE_REQUEST, "req-1", deadline),
            NOW.plus(Duration.ofHours(48)));
  }

  @Test
  void scheduleSkipsDeadlinesAtOrBelowLeadTime() {
    service.schedule(DeadlineKind.PROPOSAL, "prop-1", NOW.plus(Duration.ofHours(24)));
    service.schedule(DeadlineKind.PROPOSAL, "prop-2", NOW.plus(Duration.ofHours(12)));

    verifyNoInteractions(jobs);
  }

  @Test
  void remindOpenServiceRequestNotifiesDriverWithClientFirstName() {
    Instant deadline = NOW.plus(Duration.ofHours(24));
    ServiceRequestModel request = openRequest("req-1", deadline);
    when(serviceRequests.findByToken("req-1")).thenReturn(Optional.of(request));

    service.remind(DeadlineKind.SERVICE_REQUEST, "req-1", deadline);

    verify(events)
        .publishEvent(
            new DeadlineApproachingEvent(
                NotificationType.SERVICE_REQUEST_EXPIRING, "req-1", 2L, "Maria", deadline));
  }

  @Test
  void remindSentProposalWithoutPendingAdjustmentNotifiesClient() {
    Instant deadline = NOW.plus(Duration.ofHours(24));
    ProposalModel proposal = sentProposal(10L, "prop-1", deadline);
    when(proposals.findByToken("prop-1")).thenReturn(Optional.of(proposal));
    when(adjustments.existsByProposalIdAndAnsweredAtIsNull(10L)).thenReturn(false);

    service.remind(DeadlineKind.PROPOSAL, "prop-1", deadline);

    verify(events)
        .publishEvent(
            new DeadlineApproachingEvent(
                NotificationType.PROPOSAL_EXPIRING, "prop-1", 1L, "Carlos Souza", deadline));
  }

  @Test
  void remindSentProposalWithPendingAdjustmentNotifiesDriver() {
    Instant deadline = NOW.plus(Duration.ofHours(24));
    ProposalModel proposal = sentProposal(10L, "prop-1", deadline);
    when(proposals.findByToken("prop-1")).thenReturn(Optional.of(proposal));
    when(adjustments.existsByProposalIdAndAnsweredAtIsNull(10L)).thenReturn(true);

    service.remind(DeadlineKind.PROPOSAL, "prop-1", deadline);

    verify(events)
        .publishEvent(
            new DeadlineApproachingEvent(
                NotificationType.PROPOSAL_ADJUSTMENT_EXPIRING, "prop-1", 2L, "Maria", deadline));
  }

  @Test
  void remindContractAwaitingClientNotifiesClientWithDriverLegalName() {
    Instant sentAt = NOW.minus(Duration.ofHours(24));
    Instant deadline = sentAt.plus(Duration.ofHours(48));
    stubContract("contract-1", ContractStatus.AWAITING_SIGNATURES, sentAt, null, null);

    service.remind(DeadlineKind.CONTRACT_SIGNATURE, "contract-1", deadline);

    verify(events)
        .publishEvent(
            new DeadlineApproachingEvent(
                NotificationType.CONTRACT_SIGNATURE_EXPIRING,
                "contract-1",
                1L,
                "Carlos Ribeiro",
                deadline));
  }

  @Test
  void remindContractAwaitingDriverNotifiesDriverWithClientLegalName() {
    Instant sentAt = NOW.minus(Duration.ofHours(30));
    Instant clientSignedAt = NOW.minus(Duration.ofHours(24));
    Instant deadline = clientSignedAt.plus(Duration.ofHours(48));
    stubContract("contract-1", ContractStatus.AWAITING_SIGNATURES, sentAt, clientSignedAt, null);

    service.remind(DeadlineKind.CONTRACT_SIGNATURE, "contract-1", deadline);

    verify(events)
        .publishEvent(
            new DeadlineApproachingEvent(
                NotificationType.CONTRACT_SIGNATURE_EXPIRING,
                "contract-1",
                2L,
                "Maria Conceição",
                deadline));
  }

  @Test
  void remindToleratesDatabaseTimestampPrecisionDifference() {
    Instant stored = NOW.plus(Duration.ofHours(24));
    Instant payloadDeadline = stored.plusNanos(999_999);
    when(serviceRequests.findByToken("req-1"))
        .thenReturn(Optional.of(openRequest("req-1", stored)));

    service.remind(DeadlineKind.SERVICE_REQUEST, "req-1", payloadDeadline);

    verify(events).publishEvent(any(DeadlineApproachingEvent.class));
  }

  @Test
  void remindDropsOutdatedAnsweredExpiredOrMissingItemsWithoutError() {
    Instant deadline = NOW.plus(Duration.ofHours(24));

    ServiceRequestModel answered = openRequest("answered", deadline);
    answered.setStatus(ServiceRequestStatus.ANSWERED);
    when(serviceRequests.findByToken("answered")).thenReturn(Optional.of(answered));
    service.remind(DeadlineKind.SERVICE_REQUEST, "answered", deadline);

    ServiceRequestModel reopened = openRequest("reopened", deadline.plus(Duration.ofHours(48)));
    when(serviceRequests.findByToken("reopened")).thenReturn(Optional.of(reopened));
    service.remind(DeadlineKind.SERVICE_REQUEST, "reopened", deadline);

    ServiceRequestModel overdue = openRequest("overdue", NOW);
    when(serviceRequests.findByToken("overdue")).thenReturn(Optional.of(overdue));
    service.remind(DeadlineKind.SERVICE_REQUEST, "overdue", NOW);

    when(serviceRequests.findByToken("missing-req")).thenReturn(Optional.empty());
    service.remind(DeadlineKind.SERVICE_REQUEST, "missing-req", deadline);

    ProposalModel accepted = sentProposal(11L, "accepted", deadline);
    accepted.setStatus(ProposalStatus.ACCEPTED);
    when(proposals.findByToken("accepted")).thenReturn(Optional.of(accepted));
    service.remind(DeadlineKind.PROPOSAL, "accepted", deadline);

    ProposalModel extended = sentProposal(12L, "extended", deadline.plus(Duration.ofHours(24)));
    when(proposals.findByToken("extended")).thenReturn(Optional.of(extended));
    service.remind(DeadlineKind.PROPOSAL, "extended", deadline);

    ProposalModel overdueProposal = sentProposal(13L, "overdue-prop", NOW.minusSeconds(1));
    when(proposals.findByToken("overdue-prop")).thenReturn(Optional.of(overdueProposal));
    service.remind(DeadlineKind.PROPOSAL, "overdue-prop", NOW.minusSeconds(1));

    when(proposals.findByToken("missing-prop")).thenReturn(Optional.empty());
    service.remind(DeadlineKind.PROPOSAL, "missing-prop", deadline);

    Instant sentAt = NOW.minus(Duration.ofHours(24));
    stubContract("signed-turn", ContractStatus.AWAITING_SIGNATURES, sentAt, NOW, null);
    service.remind(
        DeadlineKind.CONTRACT_SIGNATURE, "signed-turn", sentAt.plus(Duration.ofHours(48)));

    stubContract("not-sent", ContractStatus.AWAITING_SIGNATURES, null, null, null);
    service.remind(DeadlineKind.CONTRACT_SIGNATURE, "not-sent", deadline);

    stubContract("finishing", ContractStatus.AWAITING_SIGNATURES, sentAt, sentAt, NOW);
    service.remind(DeadlineKind.CONTRACT_SIGNATURE, "finishing", deadline);

    Instant overdueSentAt = NOW.minus(Duration.ofHours(49));
    stubContract("overdue-contract", ContractStatus.AWAITING_SIGNATURES, overdueSentAt, null, null);
    service.remind(
        DeadlineKind.CONTRACT_SIGNATURE,
        "overdue-contract",
        overdueSentAt.plus(Duration.ofHours(48)));

    ContractModel withoutDocument = new ContractModel();
    withoutDocument.setId(100L);
    withoutDocument.setToken("without-doc");
    withoutDocument.setStatus(ContractStatus.AWAITING_SIGNATURES);
    withoutDocument.setClientDriver(link);
    when(contracts.findByToken("without-doc")).thenReturn(Optional.of(withoutDocument));
    when(contractDocuments.findByContractId(100L)).thenReturn(Optional.empty());
    service.remind(DeadlineKind.CONTRACT_SIGNATURE, "without-doc", deadline);

    stubContract("cancelled", ContractStatus.CANCELLED, sentAt, null, null);
    service.remind(DeadlineKind.CONTRACT_SIGNATURE, "cancelled", sentAt.plus(Duration.ofHours(48)));

    when(contracts.findByToken("missing-contract")).thenReturn(Optional.empty());
    service.remind(DeadlineKind.CONTRACT_SIGNATURE, "missing-contract", deadline);

    verify(events, never()).publishEvent(any());
  }

  private ServiceRequestModel openRequest(String token, Instant expiresAt) {
    ServiceRequestModel request = new ServiceRequestModel();
    request.setToken(token);
    request.setStatus(ServiceRequestStatus.OPEN);
    request.setExpiresAt(expiresAt);
    request.setClientDriver(link);
    return request;
  }

  private ProposalModel sentProposal(Long id, String token, Instant validUntil) {
    ProposalModel proposal = new ProposalModel();
    proposal.setId(id);
    proposal.setToken(token);
    proposal.setStatus(ProposalStatus.SENT);
    proposal.setValidUntil(validUntil);
    proposal.setClientDriver(link);
    return proposal;
  }

  private void stubContract(
      String token,
      ContractStatus status,
      Instant sentAt,
      Instant clientSignedAt,
      Instant driverSignedAt) {
    ContractModel contract = new ContractModel();
    contract.setId(99L);
    contract.setToken(token);
    contract.setStatus(status);
    contract.setClientDriver(link);
    ContractDocumentModel document = new ContractDocumentModel();
    document.setContractId(99L);
    document.setTermsSnapshot(TermsSnapshotFixtures.oneDependent());
    document.setSignatureSentAt(sentAt);
    document.setSignatureClientSignedAt(clientSignedAt);
    document.setSignatureDriverSignedAt(driverSignedAt);
    when(contracts.findByToken(token)).thenReturn(Optional.of(contract));
    if (status == ContractStatus.AWAITING_SIGNATURES) {
      when(contractDocuments.findByContractId(99L)).thenReturn(Optional.of(document));
    }
  }
}
