package br.com.vanep.contractsignature.service;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractdocument.service.SignatureDeadlinePolicy;
import br.com.vanep.contractsignature.enums.ReconciliationResult;
import br.com.vanep.contractsignature.handler.ReconcileContractSignatureJobHandler;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.service.JobService;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class SignatureSweepService {

  private static final Logger log = LoggerFactory.getLogger(SignatureSweepService.class);

  private final ContractRepository contracts;
  private final ContractDocumentRepository documents;
  private final SignatureDeadlinePolicy deadlines;
  private final ContractSignatureReconciler reconciler;
  private final ContractCancellationService cancellations;
  private final JobService jobs;
  private final TransactionTemplate transactions;
  private final Duration reconcileAfter;
  private final boolean enabled;

  public SignatureSweepService(
      ContractRepository contracts,
      ContractDocumentRepository documents,
      SignatureDeadlinePolicy deadlines,
      ContractSignatureReconciler reconciler,
      ContractCancellationService cancellations,
      JobService jobs,
      TransactionTemplate transactions,
      @Value("${vanep.signature.reconcile-after}") Duration reconcileAfter,
      @Value("${vanep.signature.enabled}") boolean enabled) {
    this.contracts = contracts;
    this.documents = documents;
    this.deadlines = deadlines;
    this.reconciler = reconciler;
    this.cancellations = cancellations;
    this.jobs = jobs;
    this.transactions = transactions;
    this.reconcileAfter = reconcileAfter;
    this.enabled = enabled;
  }

  public int sweepAwaiting(Instant now, int limit) {
    if (!enabled) {
      return 0;
    }
    int expired = 0;
    for (ContractDocumentModel document :
        documents.findDueForSignatureSweep(
            deadlines.findOverdueCutoff(now), now.minus(reconcileAfter), Limit.of(limit))) {
      if (sweep(document, now)) {
        expired++;
      }
    }
    return expired;
  }

  // A failing contract is logged and goes behind the others in the next rounds.
  boolean sweep(ContractDocumentModel document, Instant now) {
    try {
      if (deadlines.isOverdue(document, now)) {
        return expire(document, now);
      }
      requestReconciliation(document, now);
      return false;
    } catch (RuntimeException unexpected) {
      log.warn(
          "contract_signature_sweep_failed document={}",
          document.getSignatureProviderDocumentId(),
          unexpected);
      return false;
    }
  }

  void requestReconciliation(ContractDocumentModel document, Instant now) {
    transactions.executeWithoutResult(
        status -> {
          documents.markReconciled(document.getId(), now);
          jobs.enqueue(
              JobType.RECONCILE_CONTRACT_SIGNATURE,
              new ReconcileContractSignatureJobHandler.Payload(
                  document.getSignatureProviderDocumentId()));
        });
  }

  // Recorded before the reading and on its own, so it stays when the provider gives no answer.
  boolean expire(ContractDocumentModel document, Instant now) {
    transactions.executeWithoutResult(status -> documents.markReconciled(document.getId(), now));
    String providerDocumentId = document.getSignatureProviderDocumentId();
    return reconciler.reconcile(providerDocumentId) != ReconciliationResult.DOCUMENT_MISSING
        && transactions.execute(status -> cancelIfStillOverdue(providerDocumentId, now));
  }

  boolean cancelIfStillOverdue(String providerDocumentId, Instant now) {
    ContractDocumentModel document =
        documents.lockBySignatureProviderDocumentId(providerDocumentId).orElseThrow();
    boolean stillAwaiting =
        contracts
            .findById(document.getContractId())
            .filter(contract -> contract.getStatus() == ContractStatus.AWAITING_SIGNATURES)
            .isPresent();
    if (!stillAwaiting || !deadlines.isOverdue(document, now)) {
      return false;
    }
    cancellations.cancel(document, ContractCancelReason.SIGNATURE_EXPIRED, null, null);
    return true;
  }
}
