package br.com.vanep.contractsignature.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.enums.SignatureSendFailureCode;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractsignature.SignatureFlowTestBase;
import br.com.vanep.contractsignature.service.ContractSignatureService;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.model.FailedJobModel;
import br.com.vanep.job.repository.FailedJobRepository;
import br.com.vanep.job.service.FailedJobService;
import br.com.vanep.job.worker.JobWorker;
import br.com.vanep.shared.hash.Sha256;
import br.com.vanep.signature.enums.SignatureProvider;
import br.com.vanep.signature.exception.SignatureProviderException;
import br.com.vanep.signature.gateway.SignatureEnvelope;
import br.com.vanep.signature.gateway.SignatureRequest;
import br.com.vanep.signature.gateway.Signer;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(OutputCaptureExtension.class)
class SendContractForSignatureJobHandlerTest extends SignatureFlowTestBase {

  private static final String CARLOS_EMAIL = "carlos@vanep.com";
  private static final String ANA_EMAIL = "ana@vanep.com";

  @Autowired private FailedJobRepository failedJobs;
  @Autowired private FailedJobService failedJobService;
  @Autowired private ContractSignatureService contractSignatures;
  @Autowired private PlatformTransactionManager transactionManager;

  @Test
  void aPrintedContractIsSentToTheCurrentEmailsOfBothParties() {
    jdbc.update("update users set email = 'ana.new@vanep.com' where email = ?", ANA_EMAIL);

    sendContract();

    ContractDocumentModel document = findDocument();
    SignatureRequest request = gateway.createdRequests().getFirst();
    assertThat(gateway.createdRequests()).hasSize(1);
    assertThat(request.reference()).isEqualTo(contractToken);
    assertThat(request.documentName())
        .isEqualTo("Contrato nº " + contractToken + " — Ana Souza e Carlos Lima");
    assertThat(request.message()).isNotBlank();
    assertThat(Sha256.hexOf(request.pdf())).isEqualTo(document.getPdfSha256());
    assertThat(request.signersInOrder())
        .containsExactly(
            new Signer("ana.new@vanep.com", "Ana Souza", "11144477735"),
            new Signer(CARLOS_EMAIL, "Carlos Lima", "52998224725"));
    assertThat(request.deadlineAt())
        .isCloseTo(Instant.now().plus(Duration.ofHours(96)), within(1, ChronoUnit.MINUTES));

    assertThat(document.getSignatureProvider()).isEqualTo(SignatureProvider.AUTENTIQUE);
    assertThat(document.getSignatureProviderDocumentId()).isEqualTo("fake-document-1");
    assertThat(document.getSignatureSandbox()).isTrue();
    assertThat(document.getSignatureSentAt())
        .isCloseTo(Instant.now(), within(1, ChronoUnit.MINUTES));
    assertThat(document.getSignatureClientUrl()).endsWith("ana.new@vanep.com");
    assertThat(document.getSignatureDriverUrl()).endsWith(CARLOS_EMAIL);
    assertThat(findJobs(JobType.RECONCILE_CONTRACT_SIGNATURE)).isEmpty();
  }

  @Test
  void sendingAgainChangesNothing() {
    sendContract();
    ContractDocumentModel sent = findDocument();

    enqueueSending();
    runDueJobs();

    assertThat(gateway.createdRequests()).hasSize(1);
    assertThat(findDocument())
        .usingRecursiveComparison()
        .ignoringFields("template")
        .isEqualTo(sent);
    assertThat(sendJobs()).isEmpty();
  }

  @Test
  void aContractCancelledBeforeOrAfterPrintingIsNeverSent() {
    moveContractTo(ContractStatus.CANCELLED);
    printDocument();
    assertThat(sendJobs()).isEmpty();

    enqueueSending();
    runDueJobs();

    assertThat(gateway.createdRequests()).isEmpty();
    assertThat(sendJobs()).isEmpty();
  }

  @Test
  void aDocumentNotReadyYetIsNotSentAndRequestSendingSkipsQueuedOrSentDocuments() {
    transaction.executeWithoutResult(status -> contractSignatures.send(contractToken));
    assertThat(gateway.createdRequests()).isEmpty();

    printDocument();
    assertThat(sendJobs()).hasSize(1);
    transaction.executeWithoutResult(status -> contractSignatures.requestSending(contractToken));
    assertThat(sendJobs()).hasSize(1);

    runDueJobs();
    transaction.executeWithoutResult(status -> contractSignatures.requestSending(contractToken));
    assertThat(sendJobs()).isEmpty();
  }

  @Test
  void aLostAnswerNeverCreatesASecondDocument() {
    gateway.loseNextCreateAnswer();
    sendContract();

    assertThat(findDocument().getSignatureSentAt()).isNull();
    assertThat(sendJobs())
        .singleElement()
        .satisfies(
            job -> assertThat(job.getRunAt()).isAfter(Instant.now().plus(Duration.ofSeconds(20))));

    runDueJobs();

    assertThat(gateway.createdRequests()).hasSize(1);
    assertThat(findDocument().getSignatureProviderDocumentId()).isEqualTo("fake-document-1");
    assertThat(findDocument().getSignatureDriverUrl()).isNotNull();
  }

  @Test
  void aCommitThatFailsAfterTheCreationNeverCreatesASecondDocument() {
    printDocument();
    TransactionTemplate failingCommit =
        new TransactionTemplate(transactionManager) {
          @Override
          public <T> T execute(TransactionCallback<T> action) {
            return super.execute(
                status -> {
                  action.doInTransaction(status);
                  throw new IllegalStateException("The database is gone");
                });
          }
        };
    new JobWorker(jobService, handlers, failingCommit, 10, Duration.ofMinutes(5))
        .runSignatureCycle();
    assertThat(gateway.createdRequests()).hasSize(1);
    assertThat(findDocument().getSignatureSentAt()).isNull();

    runDueJobs();

    assertThat(gateway.createdRequests()).hasSize(1);
    assertThat(findDocument().getSignatureProviderDocumentId()).isEqualTo("fake-document-1");
  }

  @Test
  void aReusedDocumentGetsOnlyTheMissingLinks() {
    SignatureEnvelope existing = createAtProvider(contractToken, ANA_EMAIL, CARLOS_EMAIL);
    String clientSignature = existing.signersInOrder().getFirst().signatureId();
    String driverSignature = existing.signersInOrder().getLast().signatureId();
    gateway.createSignUrl(existing.providerDocumentId(), clientSignature);

    sendContract();

    assertThat(gateway.issuedLinks()).containsExactly(clientSignature, driverSignature);
    assertThat(findDocument().getSignatureClientSignatureId()).isEqualTo(clientSignature);
    assertThat(findDocument().getSignatureDriverSignatureId()).isEqualTo(driverSignature);
    assertThat(gateway.createdRequests()).hasSize(1);
  }

  @Test
  void aDocumentAlreadySignedByBothIsReused() {
    String id = createAtProvider(contractToken, ANA_EMAIL, CARLOS_EMAIL).providerDocumentId();
    gateway.sign(id, ANA_EMAIL, Instant.now());
    gateway.sign(id, CARLOS_EMAIL, Instant.now());

    sendContract();

    assertThat(findDocument().getSignatureProviderDocumentId()).isEqualTo(id);
    assertThat(gateway.createdRequests()).hasSize(1);
    assertThat(findJobs(JobType.RECONCILE_CONTRACT_SIGNATURE)).hasSize(1);
  }

  @Test
  void twoDocumentsForTheContractStopTheSending(CapturedOutput output) {
    createAtProvider(contractToken, ANA_EMAIL, CARLOS_EMAIL);
    createAtProvider(contractToken, ANA_EMAIL, CARLOS_EMAIL);

    assertSendingStopsForGood(2, SignatureSendFailureCode.DUPLICATE_DOCUMENT);
    assertThat(output)
        .contains("contract_signature_duplicate_found contract=" + contractToken)
        .contains("contract_signature_send_failed contract=" + contractToken)
        .contains("code=DUPLICATE_DOCUMENT");
  }

  @Test
  void aDocumentWithAnotherSignerStopsTheSending() {
    createAtProvider(contractToken, "someone@vanep.com", CARLOS_EMAIL);

    assertSendingStopsForGood(1, SignatureSendFailureCode.DUPLICATE_DOCUMENT);
  }

  @Test
  void aDocumentWithTheSignersInAnotherOrderStopsTheSending() {
    createAtProvider(contractToken, CARLOS_EMAIL, ANA_EMAIL);

    assertSendingStopsForGood(1, SignatureSendFailureCode.DUPLICATE_DOCUMENT);
  }

  @Test
  void aDocumentOutsideTheSandboxStopsTheSending() {
    gateway.createOutsideSandbox();
    createAtProvider(contractToken, ANA_EMAIL, CARLOS_EMAIL);

    assertSendingStopsForGood(1, SignatureSendFailureCode.DUPLICATE_DOCUMENT);
  }

  @Test
  void aDocumentThatCanNoLongerBeSignedStopsTheSending() {
    gateway.cancel(createAtProvider(contractToken, ANA_EMAIL, CARLOS_EMAIL).providerDocumentId());

    assertSendingStopsForGood(1, SignatureSendFailureCode.DUPLICATE_DOCUMENT);
  }

  @Test
  void theDocumentOfAnotherContractIsNeverUsed() {
    createAtProvider("anothercontracttoken00001", ANA_EMAIL, CARLOS_EMAIL);

    sendContract();

    assertThat(findDocument().getSignatureProviderDocumentId()).isEqualTo("fake-document-2");
  }

  @Test
  void aFailedLookupIsRetriedWithoutCreating() {
    gateway.failWith(SignatureProviderException.ofTransient("Provider is down", null));
    sendContract();

    assertThat(gateway.createdRequests()).isEmpty();
    assertThat(sendJobs()).hasSize(1);

    gateway.recover();
    runDueJobs();
    assertThat(findDocument().getSignatureSentAt()).isNotNull();
  }

  @Test
  void refusedCredentialsFailForGoodWithoutCreating() {
    gateway.failWith(SignatureProviderException.ofAuthFailure("Wrong key", null));

    assertSendingStopsForGood(0, SignatureSendFailureCode.PROVIDER_AUTH_FAILED);
  }

  @Test
  void rejectedClientEmailMarksTheDocumentWithInvalidClientEmail() {
    gateway.failWith(
        SignatureProviderException.ofInvalidSignerEmail(
            "Autentique refused the request: validation (signers.0.email: format_is_invalid)",
            Set.of(0),
            null));

    assertSendingStopsForGood(0, SignatureSendFailureCode.INVALID_CLIENT_EMAIL);
  }

  @Test
  void rejectedDriverEmailMarksTheDocumentWithInvalidDriverEmail() {
    gateway.failWith(
        SignatureProviderException.ofInvalidSignerEmail(
            "Autentique refused the request: validation (signers.1.email: format_is_invalid)",
            Set.of(1),
            null));

    assertSendingStopsForGood(0, SignatureSendFailureCode.INVALID_DRIVER_EMAIL);
  }

  @Test
  void rejectedBothSignerEmailsMarksTheDocumentWithInvalidSignerEmail() {
    gateway.failWith(
        SignatureProviderException.ofInvalidSignerEmail(
            "Autentique refused the request: validation (signers.0.email: format_is_invalid; signers.1.email: format_is_invalid)",
            Set.of(0, 1),
            null));

    assertSendingStopsForGood(0, SignatureSendFailureCode.INVALID_SIGNER_EMAIL);
  }

  @Test
  void exhaustingTransientAttemptsMarksProviderUnavailableAndSuccessfulReplayClearsIt() {
    gateway.failWith(SignatureProviderException.ofTransient("Provider is down", null));
    printDocument();

    for (int attempt = 0; attempt < JobType.SEND_CONTRACT_FOR_SIGNATURE.maxAttempts(); attempt++) {
      jdbc.update("update jobs set run_at = current_timestamp");
      runDueJobs();
    }

    ContractDocumentModel failed = findDocument();
    assertThat(failed.getSignatureProviderDocumentId()).isNull();
    assertThat(failed.getSignatureSendFailureCode())
        .isEqualTo(SignatureSendFailureCode.PROVIDER_UNAVAILABLE);
    assertThat(failed.getSignatureSendFailedAt()).isNotNull();
    assertThat(sendJobs()).isEmpty();
    assertThat(failedJobs.findByToken(failed.getSignatureSendJobToken()))
        .get()
        .extracting(FailedJobModel::isPermanent)
        .isEqualTo(false);

    gateway.recover();
    jdbc.update("update failed_jobs set retry_at = current_timestamp");
    assertThat(failedJobService.replayFailedJobs(10)).isEqualTo(1);
    runDueJobs();

    ContractDocumentModel recovered = findDocument();
    assertThat(recovered.getSignatureSentAt()).isNotNull();
    assertThat(recovered.getSignatureSendFailureCode()).isNull();
    assertThat(recovered.getSignatureSendFailedAt()).isNull();
    assertThat(failedJobs.findByToken(recovered.getSignatureSendJobToken())).isEmpty();
  }

  private void assertSendingStopsForGood(
      int documentsAtProvider, SignatureSendFailureCode expectedCode) {
    sendContract();

    ContractDocumentModel document = findDocument();
    assertThat(gateway.createdRequests()).hasSize(documentsAtProvider);
    assertThat(document.getSignatureProviderDocumentId()).isNull();
    assertThat(document.getSignatureSendFailureCode()).isEqualTo(expectedCode);
    assertThat(document.getSignatureSendFailedAt()).isNotNull();
    assertThat(sendJobs()).isEmpty();
    assertThat(failedJobs.findByToken(document.getSignatureSendJobToken()))
        .get()
        .extracting(FailedJobModel::isPermanent)
        .isEqualTo(true);
  }

  private SignatureEnvelope createAtProvider(String reference, String first, String second) {
    return gateway.create(
        new SignatureRequest(
            reference,
            "Contract",
            "Please sign",
            new byte[] {1},
            List.of(new Signer(first, "First", null), new Signer(second, "Second", null)),
            Instant.now().plus(Duration.ofDays(4))));
  }

  private void enqueueSending() {
    transaction.executeWithoutResult(
        status ->
            jobService.enqueue(
                JobType.SEND_CONTRACT_FOR_SIGNATURE,
                new SendContractForSignatureJobHandler.Payload(contractToken)));
  }
}
