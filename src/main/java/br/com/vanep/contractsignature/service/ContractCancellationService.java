package br.com.vanep.contractsignature.service;

import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contract.service.ContractService;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.enums.ContractRefusalReason;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.contractsignature.handler.CancelSignatureDocumentJobHandler;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.service.JobService;
import java.time.Clock;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ContractCancellationService {

  private final ContractRepository contracts;
  private final ContractService contractService;
  private final ContractDocumentRepository documents;
  private final JobService jobs;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  public ContractCancellationService(
      ContractRepository contracts,
      ContractService contractService,
      ContractDocumentRepository documents,
      JobService jobs,
      ApplicationEventPublisher events,
      Clock clock) {
    this.contracts = contracts;
    this.contractService = contractService;
    this.documents = documents;
    this.jobs = jobs;
    this.events = events;
    this.clock = clock;
  }

  // The caller has locked the document, so a sending in progress has already recorded what there is
  // to cancel at the provider.
  @Transactional(propagation = Propagation.MANDATORY)
  public void cancel(
      ContractDocumentModel lockedDocument,
      ContractCancelReason reason,
      @Nullable ContractRefusalReason refusalReason,
      @Nullable String refusalNote) {
    ContractModel contract = contracts.findById(lockedDocument.getContractId()).orElseThrow();
    contractService.cancelBySignature(contract);
    int updated =
        documents.markCancelled(
            lockedDocument.getId(), reason, refusalReason, refusalNote, clock.instant());
    if (updated == 0) {
      throw new IllegalStateException(
          "Could not record cancellation for contract document " + lockedDocument.getId());
    }
    enqueueProviderCancellation(contract.getToken(), lockedDocument, reason);
    events.publishEvent(
        new ContractSignatureEvent.Cancelled(contract.getToken(), reason, refusalReason));
  }

  void enqueueProviderCancellation(
      String contractToken, ContractDocumentModel document, ContractCancelReason reason) {
    if (!document.isSendingRequested()
        || document.getSignatureFinishedAt() != null
        || reason == ContractCancelReason.SLOT_TAKEN) {
      return;
    }
    jobs.enqueue(
        JobType.CANCEL_SIGNATURE_DOCUMENT,
        new CancelSignatureDocumentJobHandler.Payload(
            document.getSignatureProviderDocumentId(), contractToken, document.getRenderedAt()),
        findCancellationTime(document));
  }

  // A document whose creation answer was lost takes a while to show up in the provider's list.
  Instant findCancellationTime(ContractDocumentModel document) {
    return document.getSignatureProviderDocumentId() != null
        ? clock.instant()
        : clock.instant().plus(JobType.SEND_CONTRACT_FOR_SIGNATURE.backoffAfter(1));
  }
}
