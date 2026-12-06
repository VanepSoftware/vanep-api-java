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
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.contractsignature.handler.ReconcileContractSignatureJobHandler;
import br.com.vanep.contractsignature.repository.SignatureWebhookEventRepository;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.service.JobService;
import br.com.vanep.media.enums.MediaSlot;
import br.com.vanep.media.model.MediaFileModel;
import br.com.vanep.media.service.MediaFileService;
import br.com.vanep.shared.hash.Sha256;
import br.com.vanep.signature.enums.SignedFileKind;
import br.com.vanep.signature.gateway.ContractSignatureGateway;
import br.com.vanep.signature.gateway.SignatureEnvelopeState;
import br.com.vanep.signature.gateway.SignatureEnvelopeState.SignerState;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ContractSignatureReconciler {

  private static final Logger log = LoggerFactory.getLogger(ContractSignatureReconciler.class);

  // Nothing in Autentique's API tells when the final files carry the last signature, so they are
  // only fetched a while after it.
  private static final Duration FINAL_FILES_DELAY = Duration.ofMinutes(1);

  private final ContractRepository contracts;
  private final ContractService contractService;
  private final ContractDocumentRepository documents;
  private final SignatureWebhookEventRepository webhookEvents;
  private final ContractSignatureGateway gateway;
  private final MediaFileService mediaFiles;
  private final JobService jobs;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  public ContractSignatureReconciler(
      ContractRepository contracts,
      ContractService contractService,
      ContractDocumentRepository documents,
      SignatureWebhookEventRepository webhookEvents,
      ContractSignatureGateway gateway,
      MediaFileService mediaFiles,
      JobService jobs,
      ApplicationEventPublisher events,
      Clock clock) {
    this.contracts = contracts;
    this.contractService = contractService;
    this.documents = documents;
    this.webhookEvents = webhookEvents;
    this.gateway = gateway;
    this.mediaFiles = mediaFiles;
    this.jobs = jobs;
    this.events = events;
    this.clock = clock;
  }

  @Transactional
  public void recordDeliveryFailure(String providerDocumentId, Instant failedAt) {
    documents
        .findBySignatureProviderDocumentId(providerDocumentId)
        .ifPresent(document -> documents.markDeliveryFailed(document.getId(), failedAt));
  }

  // The lock lasts through the calls to the provider, so two events of the same contract never
  // store the files or sign it twice.
  @Transactional
  public void reconcile(String providerDocumentId) {
    documents
        .lockBySignatureProviderDocumentId(providerDocumentId)
        .ifPresent(document -> reconcile(document));
    webhookEvents.markProcessedByProviderDocumentId(providerDocumentId, clock.instant());
  }

  void reconcile(ContractDocumentModel document) {
    String providerDocumentId = document.getSignatureProviderDocumentId();
    ContractModel contract = contracts.findById(document.getContractId()).orElse(null);
    if (contract == null || contract.getStatus() != ContractStatus.AWAITING_SIGNATURES) {
      log.info("contract_signature_news_ignored document={}", providerDocumentId);
      return;
    }
    SignatureEnvelopeState state = gateway.find(providerDocumentId);
    if (state.deleted()) {
      log.warn("contract_signature_document_missing document={}", providerDocumentId);
      documents.markDocumentMissing(document.getId(), clock.instant());
      return;
    }
    documents.markDocumentFound(document.getId());
    SignerState client = findSigner(state, document.getSignatureClientSignatureId());
    SignerState driver = findSigner(state, document.getSignatureDriverSignatureId());
    recordSignatures(document, contract.getToken(), client, driver);
    if (client.rejectedAt() != null) {
      cancel(document, ContractCancelReason.CLIENT_REFUSED, ContractRefusalReason.OTHER);
    } else if (driver.rejectedAt() != null) {
      cancel(document, ContractCancelReason.DRIVER_REFUSED, ContractRefusalReason.OTHER);
    } else if (state.finished() && client.signedAt() != null && driver.signedAt() != null) {
      finish(document, contract.getToken(), driver.signedAt());
    }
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
    }
    if (driver.signedAt() != null) {
      documents.markDriverSigned(document.getId(), driver.signedAt());
    }
  }

  void finish(ContractDocumentModel document, String contractToken, Instant lastSignedAt) {
    Instant filesReadyAt = lastSignedAt.plus(FINAL_FILES_DELAY);
    if (filesReadyAt.isAfter(clock.instant())) {
      jobs.enqueue(
          JobType.RECONCILE_CONTRACT_SIGNATURE,
          new ReconcileContractSignatureJobHandler.Payload(
              document.getSignatureProviderDocumentId()),
          filesReadyAt);
      return;
    }
    storeFinalFiles(document, contractToken, lastSignedAt);
    ContractModel contract = requireContract(document);
    if (contractService.markSignedBySignature(contract) == SignatureOutcome.SLOT_TAKEN) {
      cancel(document, ContractCancelReason.SLOT_TAKEN, null);
      return;
    }
    events.publishEvent(new ContractSignatureEvent.Signed(contract.getToken()));
  }

  // Both files are downloaded before either is stored, and a rollback removes what was stored.
  void storeFinalFiles(ContractDocumentModel document, String contractToken, Instant finishedAt) {
    String providerDocumentId = document.getSignatureProviderDocumentId();
    byte[] signedPdf = gateway.download(providerDocumentId, SignedFileKind.SIGNED_PDF);
    byte[] pades = gateway.download(providerDocumentId, SignedFileKind.PADES);
    MediaFileModel signedPdfFile =
        mediaFiles.store(MediaSlot.CONTRACT_SIGNED_PDF, contractToken, signedPdf, null);
    MediaFileModel padesFile =
        mediaFiles.store(MediaSlot.CONTRACT_PADES_PDF, contractToken, pades, null);
    int updated =
        documents.markFinished(
            document.getId(),
            signedPdfFile.getId(),
            Sha256.hexOf(signedPdf),
            padesFile.getId(),
            finishedAt);
    if (updated == 0) {
      throw new IllegalStateException(
          "Could not record finished files for contract document " + document.getId());
    }
  }

  void cancel(
      ContractDocumentModel document,
      ContractCancelReason reason,
      @Nullable ContractRefusalReason refusalReason) {
    if (documents.markCancelled(document.getId(), reason, refusalReason, null, clock.instant())
        == 0) {
      throw new IllegalStateException(
          "Could not record cancellation for contract document " + document.getId());
    }
    ContractModel contract = requireContract(document);
    contractService.cancelBySignature(contract);
    events.publishEvent(
        new ContractSignatureEvent.Cancelled(contract.getToken(), reason, refusalReason));
  }

  // Loaded again because every conditional write on the document detaches what was loaded before.
  ContractModel requireContract(ContractDocumentModel document) {
    return contracts.findById(document.getContractId()).orElseThrow();
  }
}
