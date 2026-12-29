package br.com.vanep.contractsignature.service;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.enums.SignatureOutcome;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contract.service.ContractService;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.enums.ContractRefusalReason;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractdocument.service.SignatureDeadlinePolicy;
import br.com.vanep.contractsignature.enums.ReconciliationResult;
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.contractsignature.handler.ReconcileContractSignatureJobHandler;
import br.com.vanep.contractsignature.repository.SignatureWebhookEventRepository;
import br.com.vanep.deadlinereminder.enums.DeadlineKind;
import br.com.vanep.deadlinereminder.service.DeadlineReminderService;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.service.JobService;
import br.com.vanep.media.enums.MediaSlot;
import br.com.vanep.media.model.MediaFileModel;
import br.com.vanep.media.service.MediaFileService;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.shared.hash.Sha256;
import br.com.vanep.signature.enums.SignedFileKind;
import br.com.vanep.signature.exception.SignatureProviderException;
import br.com.vanep.signature.gateway.ContractSignatureGateway;
import br.com.vanep.signature.gateway.SignatureEnvelopeState;
import br.com.vanep.signature.gateway.SignatureEnvelopeState.SignerState;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ContractSignatureReconciler {

  private static final Logger log = LoggerFactory.getLogger(ContractSignatureReconciler.class);

  // Nothing in Autentique's API tells when the final files carry the last signature, so they are
  // only fetched a while after it.
  private static final Duration FINAL_FILES_DELAY = Duration.ofMinutes(1);

  // What the locked step decided: the result, and the last signature when the files can be fetched.
  record Applied(ReconciliationResult result, @Nullable Instant finishableSince) {

    static Applied of(ReconciliationResult result) {
      return new Applied(result, null);
    }
  }

  record FinalFiles(byte[] signedPdf, byte[] pades) {}

  private final ContractRepository contracts;
  private final ContractService contractService;
  private final ContractCancellationService cancellations;
  private final ContractDocumentRepository documents;
  private final SignatureDeadlinePolicy deadlines;
  private final SignatureWebhookEventRepository webhookEvents;
  private final ContractSignatureGateway gateway;
  private final MediaFileService mediaFiles;
  private final JobService jobs;
  private final DeadlineReminderService deadlineReminders;
  private final ApplicationEventPublisher events;
  private final TransactionTemplate ownTransaction;
  private final Clock clock;

  public ContractSignatureReconciler(
      ContractRepository contracts,
      ContractService contractService,
      ContractCancellationService cancellations,
      ContractDocumentRepository documents,
      SignatureDeadlinePolicy deadlines,
      SignatureWebhookEventRepository webhookEvents,
      ContractSignatureGateway gateway,
      MediaFileService mediaFiles,
      JobService jobs,
      DeadlineReminderService deadlineReminders,
      ApplicationEventPublisher events,
      PlatformTransactionManager transactionManager,
      Clock clock) {
    this.contracts = contracts;
    this.contractService = contractService;
    this.cancellations = cancellations;
    this.documents = documents;
    this.deadlines = deadlines;
    this.webhookEvents = webhookEvents;
    this.gateway = gateway;
    this.mediaFiles = mediaFiles;
    this.jobs = jobs;
    this.deadlineReminders = deadlineReminders;
    this.events = events;
    // The job worker already holds a transaction around each job: the document is locked only in
    // these short transactions of its own, never while the provider is asked.
    this.ownTransaction = new TransactionTemplate(transactionManager);
    this.ownTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    this.clock = clock;
  }

  public void recordDeliveryFailure(String providerDocumentId, Instant failedAt) {
    ownTransaction.executeWithoutResult(
        status ->
            documents
                .findBySignatureProviderDocumentId(providerDocumentId)
                .ifPresent(document -> documents.markDeliveryFailed(document.getId(), failedAt)));
  }

  // The provider is asked without any lock held; each write happens in a short locked transaction
  // that checks the document again, so news read meanwhile by another run is never applied twice.
  public ReconciliationResult reconcile(String providerDocumentId) {
    if (!isAwaitingSignatures(providerDocumentId)) {
      log.info("contract_signature_news_ignored document={}", providerDocumentId);
      ownTransaction.executeWithoutResult(status -> markEventsProcessed(providerDocumentId));
      return ReconciliationResult.UP_TO_DATE;
    }
    SignatureEnvelopeState state = gateway.find(providerDocumentId);
    Applied applied =
        Objects.requireNonNull(
            ownTransaction.execute(status -> applyState(providerDocumentId, state)));
    Instant finishableSince = applied.finishableSince();
    if (finishableSince != null) {
      FinalFiles files = downloadFinalFiles(providerDocumentId);
      ownTransaction.executeWithoutResult(
          status -> finish(providerDocumentId, files, finishableSince));
    }
    return applied.result();
  }

  public boolean cancelIfStillOverdue(String providerDocumentId, Instant checkedAt) {
    return Boolean.TRUE.equals(
        ownTransaction.execute(
            status -> {
              ContractDocumentModel document =
                  documents.lockBySignatureProviderDocumentId(providerDocumentId).orElse(null);
              if (document == null) {
                return false;
              }
              boolean stillAwaiting =
                  contracts
                      .findById(document.getContractId())
                      .filter(
                          contract -> contract.getStatus() == ContractStatus.AWAITING_SIGNATURES)
                      .isPresent();
              Instant effectiveNow =
                  clock.instant().isAfter(checkedAt) ? clock.instant() : checkedAt;
              if (!stillAwaiting || !deadlines.isOverdue(document, effectiveNow)) {
                return false;
              }
              cancellations.cancel(document, ContractCancelReason.SIGNATURE_EXPIRED, null, null);
              return true;
            }));
  }

  // For a user who waits for the answer: without the provider's state nothing can be decided.
  public ReconciliationResult reconcileForRequest(
      String contractToken, ContractDocumentModel document) {
    try {
      if (document.getSignatureProviderDocumentId() != null) {
        return reconcile(document.getSignatureProviderDocumentId());
      }
      return document.isSendingRequested() && isLostDocumentSigned(contractToken, document)
          ? ReconciliationResult.LOST_DOCUMENT_SIGNED
          : ReconciliationResult.UP_TO_DATE;
    } catch (SignatureProviderException unavailable) {
      log.warn("contract_signature_provider_unavailable contract={}", contractToken, unavailable);
      throw ApiProblemException.of(
          HttpStatus.SERVICE_UNAVAILABLE, "contract.signature.provider_unavailable", unavailable);
    }
  }

  boolean isLostDocumentSigned(String contractToken, ContractDocumentModel document) {
    return gateway.findByReference(contractToken, document.getRenderedAt()).stream()
        .anyMatch(envelope -> gateway.find(envelope.providerDocumentId()).finished());
  }

  // Read without a lock only to spare the provider a call; applyState checks it again.
  boolean isAwaitingSignatures(String providerDocumentId) {
    return documents
        .findBySignatureProviderDocumentId(providerDocumentId)
        .flatMap(document -> contracts.findById(document.getContractId()))
        .filter(contract -> contract.getStatus() == ContractStatus.AWAITING_SIGNATURES)
        .isPresent();
  }

  void markEventsProcessed(String providerDocumentId) {
    webhookEvents.markProcessedByProviderDocumentId(providerDocumentId, clock.instant());
  }

  Applied applyState(String providerDocumentId, SignatureEnvelopeState state) {
    markEventsProcessed(providerDocumentId);
    ContractDocumentModel document =
        documents.lockBySignatureProviderDocumentId(providerDocumentId).orElse(null);
    ContractModel contract =
        document == null ? null : contracts.findById(document.getContractId()).orElse(null);
    if (document == null
        || contract == null
        || contract.getStatus() != ContractStatus.AWAITING_SIGNATURES) {
      log.info("contract_signature_news_ignored document={}", providerDocumentId);
      return Applied.of(ReconciliationResult.UP_TO_DATE);
    }
    if (state.deleted()) {
      log.warn("contract_signature_document_missing document={}", providerDocumentId);
      documents.markDocumentMissing(document.getId(), clock.instant());
      return Applied.of(ReconciliationResult.DOCUMENT_MISSING);
    }
    documents.markDocumentFound(document.getId(), clock.instant());
    SignerState client = findSigner(state, document.getSignatureClientSignatureId());
    SignerState driver = findSigner(state, document.getSignatureDriverSignatureId());
    recordSignatures(document, contract.getToken(), client, driver);
    if (client.rejectedAt() != null) {
      cancelRejected(document, ContractCancelReason.CLIENT_REFUSED);
    } else if (driver.rejectedAt() != null) {
      cancelRejected(document, ContractCancelReason.DRIVER_REFUSED);
    } else if (state.finished() && client.signedAt() != null && driver.signedAt() != null) {
      return new Applied(
          ReconciliationResult.UP_TO_DATE, findFinishableSince(document, driver.signedAt()));
    }
    return Applied.of(ReconciliationResult.UP_TO_DATE);
  }

  // Null while the files may still lack the last signature: a job comes back for them then.
  @Nullable Instant findFinishableSince(ContractDocumentModel document, Instant driverSignedAt) {
    Instant filesReadyAt = driverSignedAt.plus(FINAL_FILES_DELAY);
    if (filesReadyAt.isAfter(clock.instant())) {
      jobs.enqueue(
          JobType.RECONCILE_CONTRACT_SIGNATURE,
          new ReconcileContractSignatureJobHandler.Payload(
              document.getSignatureProviderDocumentId()),
          filesReadyAt);
      return null;
    }
    return driverSignedAt;
  }

  void cancelRejected(ContractDocumentModel document, ContractCancelReason reason) {
    cancellations.cancel(document, reason, ContractRefusalReason.OTHER, null);
  }

  SignerState findSigner(SignatureEnvelopeState state, String signatureId) {
    return state.signersInOrder().stream()
        .filter(signer -> signer.signatureId().equals(signatureId))
        .findFirst()
        .orElseThrow(() -> new IllegalStateException("No signer " + signatureId));
  }

  // The driver is told it is their turn, so not when they have already signed.
  void recordSignatures(
      ContractDocumentModel document,
      String contractToken,
      SignerState client,
      SignerState driver) {
    if (client.signedAt() != null
        && documents.markClientSigned(document.getId(), client.signedAt()) > 0
        && driver.signedAt() == null) {
      events.publishEvent(new ContractSignatureEvent.ClientSigned(contractToken));
      if (driver.rejectedAt() == null) {
        deadlineReminders.schedule(
            DeadlineKind.CONTRACT_SIGNATURE,
            contractToken,
            deadlines.findDeadlineFrom(client.signedAt()));
      }
    }
    if (driver.signedAt() != null) {
      documents.markDriverSigned(document.getId(), driver.signedAt());
    }
  }

  // Both files are downloaded before either is stored.
  FinalFiles downloadFinalFiles(String providerDocumentId) {
    return new FinalFiles(
        gateway.download(providerDocumentId, SignedFileKind.SIGNED_PDF),
        gateway.download(providerDocumentId, SignedFileKind.PADES));
  }

  // Another run may have finished the contract while the files were downloaded.
  void finish(String providerDocumentId, FinalFiles files, Instant finishedAt) {
    ContractDocumentModel document =
        documents.lockBySignatureProviderDocumentId(providerDocumentId).orElseThrow();
    ContractModel contract = requireContract(document);
    if (contract.getStatus() != ContractStatus.AWAITING_SIGNATURES
        || document.getSignatureFinishedAt() != null) {
      return;
    }
    storeFinalFiles(document, contract.getToken(), files, finishedAt);
    if (contractService.markSignedBySignature(requireContract(document))
        == SignatureOutcome.SLOT_TAKEN) {
      cancellations.cancel(document, ContractCancelReason.SLOT_TAKEN, null, null);
      return;
    }
    events.publishEvent(new ContractSignatureEvent.Signed(contract.getToken()));
  }

  // A rollback removes what was stored.
  void storeFinalFiles(
      ContractDocumentModel document, String contractToken, FinalFiles files, Instant finishedAt) {
    MediaFileModel signedPdfFile =
        mediaFiles.store(MediaSlot.CONTRACT_SIGNED_PDF, contractToken, files.signedPdf(), null);
    MediaFileModel padesFile =
        mediaFiles.store(MediaSlot.CONTRACT_PADES_PDF, contractToken, files.pades(), null);
    int updated =
        documents.markFinished(
            document.getId(),
            signedPdfFile.getId(),
            Sha256.hexOf(files.signedPdf()),
            padesFile.getId(),
            finishedAt);
    if (updated == 0) {
      throw new IllegalStateException(
          "Could not record finished files for contract document " + document.getId());
    }
  }

  // Loaded again because every conditional write on the document detaches what was loaded before.
  ContractModel requireContract(ContractDocumentModel document) {
    return contracts.findById(document.getContractId()).orElseThrow();
  }
}
