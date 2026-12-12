package br.com.vanep.contractsignature.listener;

import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.event.JobEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
public class ContractSignatureJobFailureListener {

  private static final Logger log =
      LoggerFactory.getLogger(ContractSignatureJobFailureListener.class);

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
      case CANCEL_SIGNATURE_DOCUMENT ->
          log.error(
              "contract_signature_cancellation_failed contract={} document={} permanent={}",
              event.payload().get("contractToken"),
              event.payload().get("providerDocumentId"),
              event.permanent());
      default -> {}
    }
  }
}
