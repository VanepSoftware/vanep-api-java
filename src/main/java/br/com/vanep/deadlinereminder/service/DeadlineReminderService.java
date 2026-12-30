package br.com.vanep.deadlinereminder.service;

import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.enums.SignatureStatus;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.model.ContractDocumentModel.TermsSnapshot;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractdocument.service.SignatureDeadlinePolicy;
import br.com.vanep.deadlinereminder.enums.DeadlineKind;
import br.com.vanep.deadlinereminder.event.DeadlineApproachingEvent;
import br.com.vanep.deadlinereminder.handler.RemindDeadlineJobHandler;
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
import br.com.vanep.shared.text.PersonNames;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeadlineReminderService {

  // PostgreSQL stores microsecond timestamps while Java Instants have nanoseconds.
  static final Duration DEADLINE_TOLERANCE = Duration.ofSeconds(1);

  private final JobService jobs;
  private final ServiceRequestRepository serviceRequests;
  private final ProposalRepository proposals;
  private final ProposalAdjustmentRepository adjustments;
  private final ContractRepository contracts;
  private final ContractDocumentRepository contractDocuments;
  private final SignatureDeadlinePolicy signatureDeadlines;
  private final ApplicationEventPublisher events;
  private final Clock clock;
  private final Duration leadTime;

  public DeadlineReminderService(
      JobService jobs,
      ServiceRequestRepository serviceRequests,
      ProposalRepository proposals,
      ProposalAdjustmentRepository adjustments,
      ContractRepository contracts,
      ContractDocumentRepository contractDocuments,
      SignatureDeadlinePolicy signatureDeadlines,
      ApplicationEventPublisher events,
      Clock clock,
      @Value("${vanep.deadline-reminder.lead-time}") Duration leadTime) {
    if (!leadTime.isPositive()) {
      throw new IllegalArgumentException("vanep.deadline-reminder.lead-time must be positive.");
    }
    this.jobs = jobs;
    this.serviceRequests = serviceRequests;
    this.proposals = proposals;
    this.adjustments = adjustments;
    this.contracts = contracts;
    this.contractDocuments = contractDocuments;
    this.signatureDeadlines = signatureDeadlines;
    this.events = events;
    this.clock = clock;
    this.leadTime = leadTime;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void schedule(DeadlineKind kind, String token, Instant deadline) {
    Instant runAt = deadline.minus(leadTime);
    if (!runAt.isAfter(clock.instant())) {
      return;
    }
    jobs.enqueue(
        JobType.REMIND_DEADLINE,
        new RemindDeadlineJobHandler.Payload(kind, token, deadline),
        runAt);
  }

  @Transactional
  public void remind(DeadlineKind kind, String token, Instant expectedDeadline) {
    switch (kind) {
      case SERVICE_REQUEST -> remindServiceRequest(token, expectedDeadline);
      case PROPOSAL -> remindProposal(token, expectedDeadline);
      case CONTRACT_SIGNATURE -> remindContractSignature(token, expectedDeadline);
    }
  }

  void remindServiceRequest(String token, Instant expectedDeadline) {
    ServiceRequestModel request = serviceRequests.findByToken(token).orElse(null);
    if (request == null || request.getStatus() != ServiceRequestStatus.OPEN) {
      return;
    }
    Instant actualDeadline = request.getExpiresAt();
    if (!isStillDue(actualDeadline, expectedDeadline)) {
      return;
    }
    ClientDriverModel link = request.getClientDriver();
    events.publishEvent(
        new DeadlineApproachingEvent(
            NotificationType.SERVICE_REQUEST_EXPIRING,
            token,
            link.getDriver().getUser().getId(),
            PersonNames.findFirstName(link.getClient().getUser().getName()),
            actualDeadline));
  }

  void remindProposal(String token, Instant expectedDeadline) {
    ProposalModel proposal = proposals.findByToken(token).orElse(null);
    if (proposal == null || proposal.getStatus() != ProposalStatus.SENT) {
      return;
    }
    Instant actualDeadline = proposal.getValidUntil();
    if (!isStillDue(actualDeadline, expectedDeadline)) {
      return;
    }
    ClientDriverModel link = proposal.getClientDriver();
    boolean awaitingDriver = adjustments.existsByProposalIdAndAnsweredAtIsNull(proposal.getId());
    if (awaitingDriver) {
      events.publishEvent(
          new DeadlineApproachingEvent(
              NotificationType.PROPOSAL_ADJUSTMENT_EXPIRING,
              token,
              link.getDriver().getUser().getId(),
              PersonNames.findFirstName(link.getClient().getUser().getName()),
              actualDeadline));
      return;
    }
    events.publishEvent(
        new DeadlineApproachingEvent(
            NotificationType.PROPOSAL_EXPIRING,
            token,
            link.getClient().getUser().getId(),
            link.getDriver().getDisplayName(),
            actualDeadline));
  }

  void remindContractSignature(String token, Instant expectedDeadline) {
    ContractModel contract = contracts.findByToken(token).orElse(null);
    if (contract == null || contract.getStatus() != ContractStatus.AWAITING_SIGNATURES) {
      return;
    }
    ContractDocumentModel document =
        contractDocuments.findByContractId(contract.getId()).orElse(null);
    if (document == null) {
      return;
    }
    SignatureStatus status = SignatureStatus.deriveFrom(document, contract.getStatus());
    if (status != SignatureStatus.AWAITING_CLIENT && status != SignatureStatus.AWAITING_DRIVER) {
      return;
    }
    Instant actualDeadline = signatureDeadlines.findTurnDeadline(document, status);
    if (actualDeadline == null || !isStillDue(actualDeadline, expectedDeadline)) {
      return;
    }
    TermsSnapshot terms = document.getTermsSnapshot();
    ClientDriverModel link = contract.getClientDriver();
    if (status == SignatureStatus.AWAITING_CLIENT) {
      events.publishEvent(
          new DeadlineApproachingEvent(
              NotificationType.CONTRACT_SIGNATURE_EXPIRING,
              token,
              link.getClient().getUser().getId(),
              terms.driver().name(),
              actualDeadline));
      return;
    }
    events.publishEvent(
        new DeadlineApproachingEvent(
            NotificationType.CONTRACT_SIGNATURE_EXPIRING,
            token,
            link.getDriver().getUser().getId(),
            terms.client().name(),
            actualDeadline));
  }

  boolean isStillDue(Instant actualDeadline, Instant expectedDeadline) {
    if (!actualDeadline.isAfter(clock.instant())) {
      return false;
    }
    return Duration.between(actualDeadline, expectedDeadline).abs().compareTo(DEADLINE_TOLERANCE)
        <= 0;
  }
}
