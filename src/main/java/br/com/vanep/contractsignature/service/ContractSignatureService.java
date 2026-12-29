package br.com.vanep.contractsignature.service;

import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.enums.SignatureSendFailureCode;
import br.com.vanep.contractdocument.exception.ContractSignatureSendException;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.model.ContractDocumentModel.TermsSnapshot;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractdocument.service.SignatureDeadlinePolicy;
import br.com.vanep.contractsignature.handler.ReconcileContractSignatureJobHandler;
import br.com.vanep.contractsignature.handler.SendContractForSignatureJobHandler;
import br.com.vanep.deadlinereminder.enums.DeadlineKind;
import br.com.vanep.deadlinereminder.service.DeadlineReminderService;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.handler.PermanentJobFailureException;
import br.com.vanep.job.model.JobModel;
import br.com.vanep.job.service.FailedJobService;
import br.com.vanep.job.service.JobService;
import br.com.vanep.media.service.MediaFileService;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.signature.gateway.ContractSignatureGateway;
import br.com.vanep.signature.gateway.SignatureEnvelope;
import br.com.vanep.signature.gateway.SignatureEnvelope.SignerLink;
import br.com.vanep.signature.gateway.SignatureRequest;
import br.com.vanep.signature.gateway.Signer;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ContractSignatureService {

  private static final Logger log = LoggerFactory.getLogger(ContractSignatureService.class);

  // Both parties read the document name and message in the provider's e-mail.
  private static final Locale PT_BR = Locale.forLanguageTag("pt-BR");

  private final ContractRepository contracts;
  private final ContractDocumentRepository documents;
  private final ContractSignatureGateway gateway;
  private final MediaFileService mediaFiles;
  private final SignatureDeadlinePolicy deadlines;
  private final JobService jobs;
  private final FailedJobService failedJobs;
  private final DeadlineReminderService deadlineReminders;
  private final MessageSource messages;
  private final Clock clock;
  private final boolean sandbox;

  public ContractSignatureService(
      ContractRepository contracts,
      ContractDocumentRepository documents,
      ContractSignatureGateway gateway,
      MediaFileService mediaFiles,
      SignatureDeadlinePolicy deadlines,
      JobService jobs,
      FailedJobService failedJobs,
      DeadlineReminderService deadlineReminders,
      MessageSource messages,
      Clock clock,
      @Value("${vanep.signature.autentique.sandbox}") boolean sandbox) {
    this.contracts = contracts;
    this.documents = documents;
    this.gateway = gateway;
    this.mediaFiles = mediaFiles;
    this.deadlines = deadlines;
    this.jobs = jobs;
    this.failedJobs = failedJobs;
    this.deadlineReminders = deadlineReminders;
    this.messages = messages;
    this.clock = clock;
    this.sandbox = sandbox;
  }

  // Runs inside the transaction that made the document ready, so neither commits alone.
  @Transactional(propagation = Propagation.MANDATORY)
  public void requestSending(String contractToken) {
    contracts
        .findByToken(contractToken)
        .filter(contract -> contract.isDigitalSignature())
        .filter(contract -> contract.getStatus() == ContractStatus.AWAITING_SIGNATURES)
        .flatMap(contract -> documents.findByContractId(contract.getId()))
        .filter(
            document ->
                document.getStatus() == ContractDocumentStatus.READY
                    && !document.isSent()
                    && !jobs.isQueued(document.getSignatureSendJobToken()))
        .ifPresent(
            document ->
                documents.markSendRequested(
                    document.getId(), enqueueSending(contractToken).getToken(), clock.instant()));
  }

  @Transactional
  public void retrySending(String contractToken, boolean signingOnForDriver) {
    ContractModel contract =
        contracts
            .findByToken(contractToken)
            .orElseThrow(() -> ApiProblemException.notFound("contract.not_found"));
    if (!contract.isDigitalSignature() && !signingOnForDriver) {
      throw ApiProblemException.conflict("contract.signature.disabled");
    }
    ContractDocumentModel document =
        documents
            .lockByContractToken(contractToken)
            .orElseThrow(() -> ApiProblemException.notFound("contract.document.not_found"));
    ensureCanBeSent(contract, document);
    if (!contract.isDigitalSignature()) {
      contracts.markDigitalSignature(contract.getId());
    }

    JobModel queued = replayOrEnqueue(document.getSignatureSendJobToken(), contractToken);
    // The failed attempt may have created a document the provider does not list yet.
    Instant now = clock.instant();
    queued.setRunAt(now.plus(JobType.SEND_CONTRACT_FOR_SIGNATURE.backoffAfter(1)));
    documents.markSendRequested(document.getId(), queued.getToken(), now);
  }

  // The lock lasts through the calls to the provider: two sendings of the same contract at once
  // would create two documents.
  @Transactional(propagation = Propagation.MANDATORY)
  public void send(String contractToken) {
    ContractDocumentModel document =
        documents
            .lockByContractToken(contractToken)
            .orElseThrow(
                () ->
                    new PermanentJobFailureException(
                        "Contract document not found for contract " + contractToken));
    if (document.isSent() || document.getStatus() != ContractDocumentStatus.READY) {
      return;
    }
    contracts
        .findByToken(contractToken)
        .filter(contract -> contract.isDigitalSignature())
        .filter(contract -> contract.getStatus() == ContractStatus.AWAITING_SIGNATURES)
        .ifPresent(contract -> send(contract, document));
  }

  void send(ContractModel contract, ContractDocumentModel document) {
    SignatureRequest request = buildRequest(contract, document);
    SignatureEnvelope envelope = findOrCreate(request, document.getRenderedAt());
    SignerLink client = envelope.signersInOrder().getFirst();
    SignerLink driver = envelope.signersInOrder().getLast();
    Instant sentAt = clock.instant();
    int updated =
        documents.markSent(
            document.getId(),
            envelope.provider(),
            envelope.providerDocumentId(),
            envelope.sandbox(),
            client.signatureId(),
            driver.signatureId(),
            findOrCreateUrl(envelope, client),
            findOrCreateUrl(envelope, driver),
            sentAt);
    if (updated == 0) {
      throw new IllegalStateException(
          "Could not record sending for contract document " + document.getId());
    }
    deadlineReminders.schedule(
        DeadlineKind.CONTRACT_SIGNATURE, contract.getToken(), deadlines.findDeadlineFrom(sentAt));
  }

  // An earlier attempt may have created the document without Vanep knowing. The family already
  // got its e-mail, so it is reused or, in doubt, left for someone to look at; never duplicated.
  SignatureEnvelope findOrCreate(SignatureRequest request, Instant printedAt) {
    List<SignatureEnvelope> existing = gateway.findByReference(request.reference(), printedAt);
    if (existing.isEmpty()) {
      return gateway.create(request);
    }
    if (existing.size() > 1 || !matches(existing.getFirst(), request)) {
      List<String> ids = existing.stream().map(found -> found.providerDocumentId()).toList();
      log.error(
          "contract_signature_duplicate_found contract={} documents={}", request.reference(), ids);
      throw new ContractSignatureSendException(
          SignatureSendFailureCode.DUPLICATE_DOCUMENT,
          "Unexpected provider documents for contract " + request.reference() + ": " + ids);
    }
    enqueueReconciliation(existing.getFirst().providerDocumentId());
    return existing.getFirst();
  }

  // Someone may have signed the reused document before Vanep knew it, and that news is gone.
  void enqueueReconciliation(String providerDocumentId) {
    jobs.enqueue(
        JobType.RECONCILE_CONTRACT_SIGNATURE,
        new ReconcileContractSignatureJobHandler.Payload(providerDocumentId));
  }

  boolean matches(SignatureEnvelope envelope, SignatureRequest request) {
    return envelope.sandbox() == sandbox
        && findEmails(envelope).equals(findEmails(request))
        && (envelope.signable() || gateway.find(envelope.providerDocumentId()).finished());
  }

  List<String> findEmails(SignatureEnvelope envelope) {
    return envelope.signersInOrder().stream()
        .map(signer -> signer.email().toLowerCase(Locale.ROOT))
        .toList();
  }

  List<String> findEmails(SignatureRequest request) {
    return request.signersInOrder().stream()
        .map(signer -> signer.email().toLowerCase(Locale.ROOT))
        .toList();
  }

  String findOrCreateUrl(SignatureEnvelope envelope, SignerLink signer) {
    return signer.signUrl() != null
        ? signer.signUrl()
        : gateway.createSignUrl(envelope.providerDocumentId(), signer.signatureId());
  }

  // Names and CPFs are the ones printed in the contract; the e-mails are the current ones.
  SignatureRequest buildRequest(ContractModel contract, ContractDocumentModel document) {
    TermsSnapshot.Client client = document.getTermsSnapshot().client();
    TermsSnapshot.Driver driver = document.getTermsSnapshot().driver();
    ClientDriverModel link = contract.getClientDriver();
    return new SignatureRequest(
        contract.getToken(),
        messages.getMessage(
            "contract.signature.document_name",
            new Object[] {contract.getToken(), client.name(), driver.name()},
            PT_BR),
        messages.getMessage("contract.signature.document_message", null, PT_BR),
        readPdf(document),
        List.of(
            new Signer(link.getClient().getUser().getEmail(), client.name(), client.cpf()),
            new Signer(link.getDriver().getUser().getEmail(), driver.name(), driver.cpf())),
        deadlines.findProviderDeadline(clock.instant()));
  }

  byte[] readPdf(ContractDocumentModel document) {
    try (InputStream pdf =
        mediaFiles.openContent(mediaFiles.requireById(document.getPdfMediaId()))) {
      return pdf.readAllBytes();
    } catch (IOException unreadable) {
      throw new UncheckedIOException(unreadable);
    }
  }

  void ensureCanBeSent(ContractModel contract, ContractDocumentModel document) {
    if (document.isSent()) {
      throw ApiProblemException.conflict("contract.signature.already_sent");
    }
    if (contract.getStatus() != ContractStatus.AWAITING_SIGNATURES) {
      throw ApiProblemException.conflict("contract.signature.not_awaiting");
    }
    if (document.getStatus() != ContractDocumentStatus.READY) {
      throw ApiProblemException.conflict("contract.document.not_ready");
    }
    if (jobs.isQueued(document.getSignatureSendJobToken())) {
      throw ApiProblemException.conflict("contract.signature.send_in_progress");
    }
  }

  JobModel replayOrEnqueue(String sendJobToken, String contractToken) {
    try {
      return failedJobs.replayNow(sendJobToken).orElseGet(() -> enqueueSending(contractToken));
    } catch (DataIntegrityViolationException alreadyQueued) {
      throw ApiProblemException.conflict("contract.signature.send_in_progress");
    }
  }

  JobModel enqueueSending(String contractToken) {
    return jobs.enqueue(
        JobType.SEND_CONTRACT_FOR_SIGNATURE,
        new SendContractForSignatureJobHandler.Payload(contractToken));
  }
}
