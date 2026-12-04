package br.com.vanep.contractdocument.listener;

import br.com.vanep.contractdocument.event.ContractDocumentEvent;
import br.com.vanep.contractsignature.service.ContractSignatureService;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.event.JobEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class ContractSignatureDispatchListener {

  private static final Logger log =
      LoggerFactory.getLogger(ContractSignatureDispatchListener.class);

  private final ContractSignatureService signatures;

  public ContractSignatureDispatchListener(ContractSignatureService signatures) {
    this.signatures = signatures;
  }

  @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
  public void requestSending(ContractDocumentEvent.Ready event) {
    signatures.requestSending(event.contractToken());
  }

  @EventListener
  public void logGivenUp(JobEvent.GaveUp event) {
    JobType.fromName(event.type()).ifPresent(type -> logGivenUp(type, event));
  }

  void logGivenUp(JobType type, JobEvent.GaveUp event) {
    switch (type) {
      case RECONCILE_CONTRACT_SIGNATURE ->
          log.error(
              "contract_signature_reconciliation_failed document={} permanent={}",
              event.payload().get("providerDocumentId"),
              event.permanent());
      default -> {}
    }
  }
}
