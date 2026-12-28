package br.com.vanep.contractsignature.handler;

import static br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.clientdriver.enums.RelationshipStatus;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.enums.ContractRefusalReason;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractsignature.SignatureFlowTestBase;
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.contractsignature.repository.SignatureWebhookEventRepository;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.shared.hash.Sha256;
import br.com.vanep.signature.enums.SignatureProvider;
import br.com.vanep.signature.enums.SignedFileKind;
import br.com.vanep.user.model.UserModel;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@RecordApplicationEvents
@ExtendWith(OutputCaptureExtension.class)
class ReconcileContractSignatureJobHandlerTest extends SignatureFlowTestBase {

  private static final String ANA = "ana@vanep.com";
  private static final String CARLOS = "carlos@vanep.com";

  @Autowired private WebApplicationContext context;
  @Autowired private SignatureWebhookEventRepository webhookEvents;
  @Autowired private ApplicationEvents applicationEvents;

  @Value("${vanep.media.storage.root}")
  private Path storageRoot;

  private final Instant clientSignedAt =
      Instant.now().minus(Duration.ofMinutes(10)).truncatedTo(ChronoUnit.SECONDS);
  private final Instant driverSignedAt = clientSignedAt.plus(Duration.ofMinutes(5));
  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    sendContract();
  }

  @Test
  void theClientsSignatureIsRecordedAndAnnouncedOnce() {
    reconcile(providerId());
    assertThat(findDocument().getSignatureClientSignedAt()).isNull();

    gateway.sign(providerId(), ANA, clientSignedAt);

    reconcile(providerId());
    reconcile(providerId());

    assertThat(findDocument().getSignatureClientSignedAt()).isEqualTo(clientSignedAt);
    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.AWAITING_SIGNATURES);
    assertThat(signatureEvents())
        .containsExactly(new ContractSignatureEvent.ClientSigned(contractToken));
  }

  @Test
  void bothSignaturesMakeTheContractSignedAndStoreBothFiles() throws Exception {
    signBoth(providerId());
    recordWebhookEvent(providerId());

    reconcile(providerId());

    ContractDocumentModel document = findDocument();
    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.SIGNED);
    assertThat(findLinkStatus()).isEqualTo(RelationshipStatus.ACTIVE.name());
    assertThat(document.getSignatureClientSignedAt()).isEqualTo(clientSignedAt);
    assertThat(document.getSignatureDriverSignedAt()).isEqualTo(driverSignedAt);
    assertThat(document.getSignatureFinishedAt()).isEqualTo(driverSignedAt);
    assertThat(document.getSignedPdfSha256())
        .isEqualTo(Sha256.hexOf(gateway.download(providerId(), SignedFileKind.SIGNED_PDF)));
    assertThat(document.getPadesMediaId()).isNotNull();
    assertThat(webhookEvents.findAll()).allMatch(event -> event.getProcessedAt() != null);
    assertThat(signatureEvents()).containsExactly(new ContractSignatureEvent.Signed(contractToken));

    List<String> reads = gateway.reads();
    reconcile(providerId());

    assertThat(findDocument().getSignedPdfMediaId()).isEqualTo(document.getSignedPdfMediaId());
    assertThat(gateway.reads()).isEqualTo(reads);
    assertThat(countSignedFiles()).isEqualTo(2);
    assertThat(signatureEvents()).hasSize(1);
  }

  // Right after the last signature, the provider may still serve a file without it.
  @Test
  void theFinalFilesAreStoredOnlyAMinuteAfterTheLastSignature() throws IOException {
    Instant justNow = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    gateway.sign(providerId(), ANA, clientSignedAt);
    gateway.sign(providerId(), CARLOS, justNow);

    reconcile(providerId());

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.AWAITING_SIGNATURES);
    assertThat(findDocument().getSignatureDriverSignedAt()).isEqualTo(justNow);
    assertThat(countSignedFiles()).isZero();
    assertThat(findJobs(JobType.RECONCILE_CONTRACT_SIGNATURE))
        .singleElement()
        .satisfies(
            job -> assertThat(job.getRunAt()).isEqualTo(justNow.plus(Duration.ofMinutes(1))));
  }

  @Test
  void aMissingFileLeavesNothingHalfDoneAndIsRetried() throws IOException {
    signBoth(providerId());
    gateway.withholdFile(SignedFileKind.PADES);

    reconcile(providerId());

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.AWAITING_SIGNATURES);
    assertThat(findDocument().getSignedPdfMediaId()).isNull();
    assertThat(findDocument().getSignatureDriverSignedAt()).isEqualTo(driverSignedAt);
    assertThat(countSignedFiles()).isZero();

    gateway.withholdFile(null);
    runDueJobs();
    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.SIGNED);
    assertThat(countSignedFiles()).isEqualTo(2);
  }

  // A signed contract without its files would have no proof.
  @Test
  void aFileThatNeverComesLeavesBothSignaturesAndAnErrorInTheLog(CapturedOutput output) {
    Instant justNow = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    gateway.withholdFile(SignedFileKind.PADES);
    gateway.sign(providerId(), ANA, clientSignedAt);
    gateway.sign(providerId(), CARLOS, justNow);
    reconcile(providerId());

    // An older signature stands for the minute that passes before the files are fetched.
    gateway.sign(providerId(), CARLOS, driverSignedAt);
    runJobsUntilGone(JobType.RECONCILE_CONTRACT_SIGNATURE);

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.AWAITING_SIGNATURES);
    assertThat(findDocument().getSignatureClientSignedAt()).isEqualTo(clientSignedAt);
    assertThat(findDocument().getSignatureDriverSignedAt()).isEqualTo(justNow);
    assertThat(output)
        .contains(
            "contract_signature_reconciliation_failed document=" + providerId() + " permanent=");
  }

  @Test
  void aFailureAfterStoringTheFilesLeavesNoFileBehind() throws IOException {
    signBoth(providerId());
    // The document stops being READY only to make the last step fail.
    jdbc.update("update contract_document set status = 'PENDING'");

    reconcile(providerId());

    assertThat(findDocument().getSignedPdfMediaId()).isNull();
    assertThat(countSignedFiles()).isZero();
  }

  // The second one finishes the contract while the first still downloads the files.
  @Test
  void twoReconciliationsAtOnceFinishTheContractOnce() throws IOException {
    signBoth(providerId());
    String id = providerId();
    gateway.runDuringNextDownload(
        () -> reconcileInBackground(id).orTimeout(10, TimeUnit.SECONDS).join());

    reconcileInBackground(id).join();

    assertThat(gateway.reads()).containsExactly(id, id);
    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.SIGNED);
    assertThat(countSignedFiles()).isEqualTo(2);
    assertThat(findDocument().getSignatureFinishedAt()).isNotNull();
  }

  @Test
  void finishingTwiceOnTheSameThreadPublishesSignedOnce() throws IOException {
    signBoth(providerId());

    reconcile(providerId());
    reconcile(providerId());

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.SIGNED);
    assertThat(countSignedFiles()).isEqualTo(2);
    assertThat(signatureEvents()).containsExactly(new ContractSignatureEvent.Signed(contractToken));
  }

  @Test
  void theSecondContractOfTheSameSlotIsCancelledAndKeepsItsFiles() throws Exception {
    String first = contractToken;
    String second = sendContractForTheSameChild();
    String secondId = findDocument(second).getSignatureProviderDocumentId();
    signBoth(providerId());
    gateway.sign(secondId, "bruno@vanep.com", clientSignedAt);
    gateway.sign(secondId, CARLOS, driverSignedAt);

    // Both reconciliations finish before the competing-retirement job runs (the race window).
    reconcileTogether(providerId(), secondId);

    assertThat(findStatus(first)).isEqualTo(ContractStatus.SIGNED);
    assertThat(findStatus(second)).isEqualTo(ContractStatus.CANCELLED);
    assertThat(findDocument(second).getCancelReason()).isEqualTo(ContractCancelReason.SLOT_TAKEN);
    assertThat(findDocument(second).getSignedPdfMediaId()).isNotNull();
    assertThat(gateway.isCancelled(secondId)).isFalse();
    assertThat(findJobs(JobType.CANCEL_SIGNATURE_DOCUMENT)).isEmpty();
    assertThat(signatureEvents())
        .containsExactly(
            new ContractSignatureEvent.Signed(first),
            new ContractSignatureEvent.Cancelled(second, ContractCancelReason.SLOT_TAKEN, null));
    mockMvc
        .perform(get("/api/contracts/" + second + "/document/signed").with(admin("show_contract")))
        .andExpect(status().isOk())
        .andExpect(content().contentType(MediaType.APPLICATION_PDF));
  }

  @Test
  void theSecondContractOfTheSameSlotInANonOverlappingTermAlsoReachesSigned() {
    String first = contractToken;
    String second = sendContractForTheSameChild();
    String secondId = findDocument(second).getSignatureProviderDocumentId();
    jdbc.update(
        "update contract set starts_on = ?, ends_on = ? where token = ?",
        LocalDate.of(2027, 2, 1),
        LocalDate.of(2027, 12, 15),
        first);
    jdbc.update(
        "update contract set starts_on = ?, ends_on = ? where token = ?",
        LocalDate.of(2028, 2, 1),
        LocalDate.of(2028, 12, 15),
        second);
    signBoth(providerId());
    gateway.sign(secondId, "bruno@vanep.com", clientSignedAt);
    gateway.sign(secondId, CARLOS, driverSignedAt);

    reconcile(providerId());
    reconcile(secondId);

    assertThat(findStatus(first)).isEqualTo(ContractStatus.SIGNED);
    assertThat(findStatus(second)).isEqualTo(ContractStatus.SIGNED);
  }

  @Test
  void termsTouchingOnOneDayStillConflictOnSignature() {
    String first = contractToken;
    String second = sendContractForTheSameChild();
    String secondId = findDocument(second).getSignatureProviderDocumentId();
    jdbc.update(
        "update contract set starts_on = ?, ends_on = ? where token = ?",
        LocalDate.of(2027, 2, 1),
        LocalDate.of(2027, 12, 15),
        first);
    jdbc.update(
        "update contract set starts_on = ?, ends_on = ? where token = ?",
        LocalDate.of(2027, 12, 15),
        LocalDate.of(2028, 6, 30),
        second);
    signBoth(providerId());
    gateway.sign(secondId, "bruno@vanep.com", clientSignedAt);
    gateway.sign(secondId, CARLOS, driverSignedAt);

    // Both reconciliations finish before the competing-retirement job runs (the race window).
    reconcileTogether(providerId(), secondId);

    assertThat(findStatus(first)).isEqualTo(ContractStatus.SIGNED);
    assertThat(findStatus(second)).isEqualTo(ContractStatus.CANCELLED);
    assertThat(findDocument(second).getCancelReason()).isEqualTo(ContractCancelReason.SLOT_TAKEN);
  }

  @Test
  void aRejectionAtTheProviderCancelsTheContract() {
    gateway.reject(providerId(), CARLOS, driverSignedAt);

    reconcile(providerId());

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.CANCELLED);
    assertThat(findDocument().getCancelReason()).isEqualTo(ContractCancelReason.DRIVER_REFUSED);
    assertThat(findDocument().getRefusalReason()).isEqualTo(ContractRefusalReason.OTHER);
    assertThat(gateway.isCancelled(providerId())).isTrue();
  }

  @Test
  void aClientRejectionAtTheProviderCancelsTheContract() {
    gateway.reject(providerId(), ANA, clientSignedAt);

    reconcile(providerId());

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.CANCELLED);
    assertThat(findDocument().getCancelReason()).isEqualTo(ContractCancelReason.CLIENT_REFUSED);
    assertThat(findDocument().getRefusalReason()).isEqualTo(ContractRefusalReason.OTHER);
  }

  @Test
  void lateNewsOnAClosedContractChangesNothing() {
    moveContractTo(ContractStatus.CANCELLED);
    signBoth(providerId());
    recordWebhookEvent(providerId());

    reconcile(providerId());

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.CANCELLED);
    assertThat(findDocument().getSignatureClientSignedAt()).isNull();
    assertThat(signatureEvents()).isEmpty();
    assertThat(webhookEvents.findAll()).allMatch(event -> event.getProcessedAt() != null);
  }

  @Test
  void anUnknownOrDeletedDocumentChangesNothing() {
    recordWebhookEvent("unknown");
    reconcile("unknown");
    assertThat(webhookEvents.findAll()).allMatch(event -> event.getProcessedAt() != null);

    gateway.delete(providerId());
    reconcile(providerId());

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.AWAITING_SIGNATURES);
    assertThat(findJobs(JobType.RECONCILE_CONTRACT_SIGNATURE)).isEmpty();
  }

  @Test
  void aDocumentGoneFromTheProviderIsMarkedUntilItIsBack() {
    String id = providerId();
    gateway.delete(id);
    reconcile(id);
    Instant firstAnswer = findDocument().getSignatureDocumentMissingAt();
    assertThat(firstAnswer).isNotNull();

    reconcile(id);
    assertThat(findDocument().getSignatureDocumentMissingAt()).isAfter(firstAnswer);

    gateway.restore(id);
    reconcile(id);
    assertThat(findDocument().getSignatureDocumentMissingAt()).isNull();
  }

  @Test
  void thePartiesAndTheAdminOpenTheSignedPdf() throws Exception {
    UserModel bruno = createClient("Bruno Lima", "bruno@vanep.com", "12345678909").getUser();
    openSigned(as(ana.getUser()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("contract.signature.not_signed"));
    findContract().andExpect(jsonPath("$.signature.signedPdfSha256").value(nullValue()));

    signBoth(providerId());
    String original = findDocument().getPdfSha256();
    reconcile(providerId());

    String hash = findDocument().getSignedPdfSha256();
    findContract().andExpect(jsonPath("$.signature.signedPdfSha256").value(hash));
    for (JwtRequestPostProcessor caller :
        List.of(as(ana.getUser()), as(carlos.getUser()), admin("show_contract"))) {
      byte[] pdf =
          openSigned(caller)
              .andExpect(status().isOk())
              .andReturn()
              .getResponse()
              .getContentAsByteArray();
      assertThat(Sha256.hexOf(pdf)).isEqualTo(hash);
    }
    openSigned(as(bruno)).andExpect(status().isForbidden());
    openSigned(admin("list_contracts")).andExpect(status().isForbidden());

    byte[] unchanged =
        mockMvc
            .perform(get("/api/contracts/" + contractToken + "/document").with(as(ana.getUser())))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    assertThat(Sha256.hexOf(unchanged)).isEqualTo(original);
  }

  private String providerId() {
    return findDocument().getSignatureProviderDocumentId();
  }

  private void signBoth(String providerDocumentId) {
    gateway.sign(providerDocumentId, ANA, clientSignedAt);
    gateway.sign(providerDocumentId, CARLOS, driverSignedAt);
  }

  private void reconcile(String providerDocumentId) {
    reconcileTogether(providerDocumentId);
  }

  private void reconcileTogether(String... providerDocumentIds) {
    transaction.executeWithoutResult(
        status -> {
          for (String id : providerDocumentIds) {
            jobService.enqueue(
                JobType.RECONCILE_CONTRACT_SIGNATURE,
                new ReconcileContractSignatureJobHandler.Payload(id));
          }
        });
    worker.runCycle();
    // The final files come in a job of their own.
    worker.runCycle();
  }

  private CompletableFuture<Void> reconcileInBackground(String providerDocumentId) {
    return CompletableFuture.runAsync(
        () ->
            transaction.executeWithoutResult(
                status ->
                    handlers
                        .findHandler(JobType.RECONCILE_CONTRACT_SIGNATURE)
                        .map(ReconcileContractSignatureJobHandler.class::cast)
                        .orElseThrow()
                        .perform(
                            new ReconcileContractSignatureJobHandler.Payload(providerDocumentId))));
  }

  private String sendContractForTheSameChild() {
    String second = acceptContractOf(createClient("Bruno Lima", "bruno@vanep.com", "12345678909"));
    sendContract();
    jdbc.update(
        "update contract_item set dependent_id = (select min(dependent_id) from contract_item)");
    return second;
  }

  private void recordWebhookEvent(String providerDocumentId) {
    transaction.executeWithoutResult(
        status ->
            webhookEvents.insertIfAbsent(
                SignatureProvider.AUTENTIQUE,
                "event-" + providerDocumentId,
                "document.finished",
                providerDocumentId,
                Instant.now()));
  }

  private List<ContractSignatureEvent> signatureEvents() {
    return applicationEvents.stream(ContractSignatureEvent.class).toList();
  }

  private String findLinkStatus() {
    return jdbc.queryForObject(
        "select l.status from client_driver l join contract c on c.client_driver_id = l.id"
            + " where c.token = ?",
        String.class,
        contractToken);
  }

  private long countSignedFiles() throws IOException {
    long rows =
        jdbc.queryForObject(
            "select count(*) from media_file where object_key like 'contract/%/signed/%'"
                + " or object_key like 'contract/%/pades/%'",
            Long.class);
    long files = 0;
    for (String token : jdbc.queryForList("select token from contract", String.class)) {
      Path folder = storageRoot.resolve("contract").resolve(token);
      if (Files.exists(folder)) {
        try (Stream<Path> paths = Files.walk(folder)) {
          files +=
              paths
                  .filter(path -> Files.isRegularFile(path))
                  .filter(path -> !path.toString().contains("/document/"))
                  .count();
        }
      }
    }
    assertThat(files).as("files on disk match the rows").isEqualTo(rows);
    return rows;
  }

  private ResultActions openSigned(JwtRequestPostProcessor caller) throws Exception {
    return mockMvc.perform(
        get("/api/contracts/" + contractToken + "/document/signed").with(caller));
  }

  private ResultActions findContract() throws Exception {
    return mockMvc.perform(get("/api/contracts/" + contractToken).with(as(ana.getUser())));
  }

  private JwtRequestPostProcessor admin(String authority) {
    return jwt()
        .jwt(token -> token.subject("admin@vanep.com"))
        .authorities(new SimpleGrantedAuthority(authority));
  }
}
