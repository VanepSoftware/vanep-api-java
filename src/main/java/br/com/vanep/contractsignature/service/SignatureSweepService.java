package br.com.vanep.contractsignature.service;

import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractdocument.service.SignatureDeadlinePolicy;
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

  private final ContractDocumentRepository documents;
  private final SignatureDeadlinePolicy deadlines;
  private final JobService jobs;
  private final TransactionTemplate transactions;
  private final Duration reconcileAfter;
  private final boolean enabled;

  public SignatureSweepService(
      ContractDocumentRepository documents,
      SignatureDeadlinePolicy deadlines,
      JobService jobs,
      TransactionTemplate transactions,
      @Value("${vanep.signature.reconcile-after}") Duration reconcileAfter,
      @Value("${vanep.signature.enabled}") boolean enabled) {
    this.documents = documents;
    this.deadlines = deadlines;
    this.jobs = jobs;
    this.transactions = transactions;
    this.reconcileAfter = reconcileAfter;
    this.enabled = enabled;
  }

  public int sweepAwaiting(Instant now, int limit) {
    if (!enabled) {
      return 0;
    }
    int queued = 0;
    for (ContractDocumentModel document :
        documents.findDueForSignatureSweep(
            deadlines.findOverdueCutoff(now),
            deadlines.deadlineSeconds(),
            now.minus(reconcileAfter),
            Limit.of(limit))) {
      if (requestReconciliation(document, now)) {
        queued++;
      }
    }
    return queued;
  }

  boolean requestReconciliation(ContractDocumentModel document, Instant now) {
    try {
      Instant expireAsOf = deadlines.isOverdue(document, now) ? now : null;
      transactions.executeWithoutResult(
          status -> {
            documents.markReconciled(document.getId(), now);
            jobs.enqueue(
                JobType.RECONCILE_CONTRACT_SIGNATURE,
                new ReconcileContractSignatureJobHandler.Payload(
                    document.getSignatureProviderDocumentId(), null, expireAsOf));
          });
      return true;
    } catch (RuntimeException unexpected) {
      log.warn(
          "contract_signature_sweep_failed document={}",
          document.getSignatureProviderDocumentId(),
          unexpected);
      return false;
    }
  }
}
