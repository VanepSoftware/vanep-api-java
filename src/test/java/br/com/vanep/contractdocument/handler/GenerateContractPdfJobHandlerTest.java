package br.com.vanep.contractdocument.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.enums.ContractDocumentFailureCode;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.listener.ContractDocumentFailureListener;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractdocument.service.ContractPdfService;
import br.com.vanep.contracttemplate.enums.ContractTemplateStatus;
import br.com.vanep.contracttemplate.enums.ContractTemplateType;
import br.com.vanep.contracttemplate.model.ContractTemplateModel;
import br.com.vanep.contracttemplate.repository.ContractTemplateRepository;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.job.enums.JobQueue;
import br.com.vanep.job.enums.JobStatus;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.handler.JobHandlerRegistry;
import br.com.vanep.job.model.FailedJobModel;
import br.com.vanep.job.model.JobModel;
import br.com.vanep.job.repository.FailedJobRepository;
import br.com.vanep.job.repository.JobRepository;
import br.com.vanep.job.service.FailedJobService;
import br.com.vanep.job.service.JobService;
import br.com.vanep.job.worker.JobWorker;
import br.com.vanep.media.model.MediaFileModel;
import br.com.vanep.media.repository.MediaFileRepository;
import br.com.vanep.media.storage.StorageException;
import br.com.vanep.media.storage.StorageService;
import br.com.vanep.notification.enums.NotificationType;
import br.com.vanep.notification.repository.NotificationRepository;
import br.com.vanep.proposal.controller.ProposalControllerFixtures;
import br.com.vanep.proposal.dto.ProposalAcceptRequestDTO;
import br.com.vanep.proposal.service.ProposalService;
import br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures;
import br.com.vanep.shared.hash.Sha256;
import br.com.vanep.vehicle.model.VehicleModel;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class GenerateContractPdfJobHandlerTest {

  @Autowired private ApplicationContext context;
  @Autowired private ProposalService proposals;
  @Autowired private ContractRepository contracts;
  @Autowired private ContractDocumentRepository documents;
  @Autowired private ContractTemplateRepository templates;
  @Autowired private JobService jobService;
  @Autowired private FailedJobService failedJobService;
  @Autowired private JobRepository jobs;
  @Autowired private FailedJobRepository failedJobs;
  @Autowired private JobHandlerRegistry handlers;
  @Autowired private MediaFileRepository mediaFiles;
  @Autowired private NotificationRepository notifications;
  @Autowired private TransactionTemplate transaction;
  @Autowired private JdbcTemplate jdbc;

  @MockitoSpyBean private ContractPdfService pdfService;
  @MockitoSpyBean private StorageService storage;
  @MockitoSpyBean private ContractDocumentFailureListener failureListener;

  @Value("${vanep.media.storage.root}")
  private String storageRoot;

  private JobWorker worker;
  private ClientModel ana;
  private DriverModel carlos;
  private String contractToken;

  @BeforeEach
  void setUp() {
    reset(pdfService, storage, failureListener);
    worker = new JobWorker(jobService, handlers, transaction, 10, Duration.ofMinutes(5));
    ServiceRequestControllerFixtures fixtures = new ServiceRequestControllerFixtures(context);
    ProposalControllerFixtures proposalFixtures = new ProposalControllerFixtures(context);
    ana = fixtures.createReadyClient("Ana Souza", "ana@vanep.com", "11144477735");
    carlos = fixtures.createAvailableDriver("Carlos Lima", "carlos@vanep.com", "52998224725");
    DependentModel lucas =
        fixtures.createDependentGoingEveryWeekday(ana, "Lucas Souza", LocalDate.of(2016, 5, 4));
    VehicleModel van = proposalFixtures.createVehicle(carlos, "VAN1A23");
    proposalFixtures.publishContractTemplate();
    String requestToken = fixtures.sendRequest(ana, carlos, lucas);
    String proposalToken = proposalFixtures.sendProposal(carlos, requestToken, van, lucas);
    contractToken =
        proposals
            .accept(
                ana.getUser().getToken(), proposalToken, new ProposalAcceptRequestDTO(true), false)
            .contractToken();
  }

  @AfterEach
  void tearDown() {
    reset(pdfService, storage, failureListener);
  }

  @Test
  void printsPendingDocumentToReadyStoresPdfAndIsIdempotentOnRepeat() throws IOException {
    worker.runGeneralCycle();

    ContractDocumentModel ready = documentOf(contractToken);
    assertThat(ready.getStatus()).isEqualTo(ContractDocumentStatus.READY);
    assertThat(ready.getRenderedAt()).isNotNull();
    assertThat(ready.getPdfMediaId()).isNotNull();
    assertThat(ready.getPdfSha256()).hasSize(64);
    assertThat(jobs.findAll().stream().filter(j -> j.getType().equals("GENERATE_CONTRACT_PDF")))
        .isEmpty();

    MediaFileModel stored = mediaFiles.findById(ready.getPdfMediaId()).orElseThrow();
    byte[] bytes;
    try (var stream = storage.open(stored.getObjectKey())) {
      bytes = stream.readAllBytes();
    }
    assertThat(Sha256.hexOf(bytes)).isEqualTo(ready.getPdfSha256());

    long filesBeforeRepeat = contractFileCount();
    transaction.executeWithoutResult(
        status ->
            jobService.enqueue(
                JobType.GENERATE_CONTRACT_PDF,
                new GenerateContractPdfJobHandler.Payload(contractToken)));
    worker.runGeneralCycle();

    ContractDocumentModel afterRepeat = documentOf(contractToken);
    assertThat(afterRepeat.getPdfMediaId()).isEqualTo(ready.getPdfMediaId());
    assertThat(afterRepeat.getPdfSha256()).isEqualTo(ready.getPdfSha256());
    assertThat(contractFileCount()).isEqualTo(filesBeforeRepeat);
    assertThat(
            notifications.findAll().stream()
                .filter(n -> n.getType() == NotificationType.CONTRACT_DOCUMENT_READY))
        .isEmpty();
  }

  @Test
  void usesRecordedTemplateVersionEvenAfterANewerVersionIsPublished() {
    ContractTemplateModel v1 = templates.findAll().getFirst();
    v1.setStatus(ContractTemplateStatus.ARCHIVED);
    templates.save(v1);

    ContractTemplateModel v2 = new ContractTemplateModel();
    v2.setContractType(ContractTemplateType.CONTRACT);
    v2.setVersion(2);
    v2.setStatus(ContractTemplateStatus.PUBLISHED);
    v2.setResourcePath("templates/contract/missing-v2.html");
    v2.setBodySha256("f".repeat(64));
    v2.setPublishedAt(Instant.now());
    templates.save(v2);

    worker.runGeneralCycle();

    ContractDocumentModel ready = documentOf(contractToken);
    assertThat(ready.getStatus()).isEqualTo(ContractDocumentStatus.READY);
    assertThat(ready.getTemplate().getVersion()).isEqualTo(1);
  }

  @Test
  void tamperedTemplateFailsPermanentlyWithTemplateChangedAndLogsOnce() {
    ListAppender<ILoggingEvent> logs = captureFailureLogs();
    jdbc.update("update contract_template set body_sha256 = ?", "0".repeat(64));

    worker.runGeneralCycle();

    ContractDocumentModel failed = documentOf(contractToken);
    assertThat(failed.getStatus()).isEqualTo(ContractDocumentStatus.FAILED);
    assertThat(failed.getFailureCode()).isEqualTo(ContractDocumentFailureCode.TEMPLATE_CHANGED);
    assertThat(failed.getFailedAt()).isNotNull();

    FailedJobModel failedJob = failedJobs.findByToken(failed.getRenderJobToken()).orElseThrow();
    assertThat(failedJob.isPermanent()).isTrue();
    assertThat(failedJob.getRetryAt()).isNull();
    assertThat(logs.list)
        .filteredOn(e -> e.getLevel() == Level.ERROR)
        .extracting(ILoggingEvent::getFormattedMessage)
        .containsExactly(
            "contract_document_failed contract=" + contractToken + " code=TEMPLATE_CHANGED");

    // Replaying without fixing the hash fails again without duplicating the alert log.
    failedJobService.replayNow(failed.getRenderJobToken());
    worker.runGeneralCycle();
    assertThat(logs.list)
        .filteredOn(e -> e.getLevel() == Level.ERROR)
        .extracting(ILoggingEvent::getFormattedMessage)
        .hasSize(1);
  }

  @Test
  void renderingErrorFailsPermanentlyWithRenderFailed() {
    doThrow(new IllegalStateException("broken layout")).when(pdfService).render(anyString(), any());

    worker.runGeneralCycle();

    ContractDocumentModel failed = documentOf(contractToken);
    assertThat(failed.getStatus()).isEqualTo(ContractDocumentStatus.FAILED);
    assertThat(failed.getFailureCode()).isEqualTo(ContractDocumentFailureCode.RENDER_FAILED);
    assertThat(failedJobs.findByToken(failed.getRenderJobToken())).isPresent();
    assertThat(failedJobs.findByToken(failed.getRenderJobToken()).orElseThrow().isPermanent())
        .isTrue();
  }

  @Test
  void storageFailureRetriesGivesUpWithStorageFailedAndRecoversOnReplayWithLateNotification()
      throws IOException {
    doThrow(new StorageException("disk full", new IOException("ENOSPC")))
        .when(storage)
        .upload(anyString(), any(), anyString(), anyLong());

    for (int attempt = 1; attempt <= JobType.GENERATE_CONTRACT_PDF.maxAttempts(); attempt++) {
      makePdfJobsDueNow();
      worker.runGeneralCycle();
    }

    ContractDocumentModel failed = documentOf(contractToken);
    assertThat(failed.getStatus()).isEqualTo(ContractDocumentStatus.FAILED);
    assertThat(failed.getFailureCode()).isEqualTo(ContractDocumentFailureCode.STORAGE_FAILED);
    FailedJobModel failedRow = failedJobs.findByToken(failed.getRenderJobToken()).orElseThrow();
    assertThat(failedRow.isPermanent()).isFalse();
    assertThat(failedRow.getRetryAt()).isNotNull();

    // Storage recovers -> replay succeeds -> READY + failed_jobs cleared + client notified.
    reset(storage);
    failedJobService.replayNow(failed.getRenderJobToken());
    worker.runGeneralCycle();

    ContractDocumentModel recovered = documentOf(contractToken);
    assertThat(recovered.getStatus()).isEqualTo(ContractDocumentStatus.READY);
    assertThat(recovered.getFailureCode()).isNull();
    assertThat(recovered.getFailedAt()).isNull();
    assertThat(failedJobs.findByToken(failed.getRenderJobToken())).isEmpty();

    var readyNotifications =
        notifications.findAll().stream()
            .filter(n -> n.getType() == NotificationType.CONTRACT_DOCUMENT_READY)
            .toList();
    assertThat(readyNotifications).hasSize(1);
    assertThat(readyNotifications.getFirst().getUserId()).isEqualTo(ana.getUser().getId());
    assertThat(readyNotifications.getFirst().getTitle()).isEqualTo("Seu contrato está pronto");
    assertThat(readyNotifications.getFirst().getBody()).isEqualTo("Revise o contrato");
    assertThat(readyNotifications.getFirst().getData())
        .containsEntry("contractToken", contractToken);
  }

  @Test
  void stuckJobExhaustionMarksDocumentFailedWithoutDetachingSiblingStuckJobs() {
    ContractDocumentModel doc = documentOf(contractToken);
    JobModel pdfJob =
        jobs.findAll().stream()
            .filter(j -> j.getToken().equals(doc.getRenderJobToken()))
            .findFirst()
            .orElseThrow();
    pdfJob.setAttempts(pdfJob.getMaxAttempts() - 1);
    pdfJob.setStatus(JobStatus.PROCESSING);
    pdfJob.setLockedAt(Instant.now().minus(Duration.ofMinutes(10)));
    pdfJob.setLockedBy("dead-worker");
    jobs.save(pdfJob);

    JobModel siblingPush =
        transaction.execute(
            status ->
                jobService.enqueue(JobType.SEND_PUSH, Map.of("notificationToken", "sibling-push")));
    siblingPush.setStatus(JobStatus.PROCESSING);
    siblingPush.setLockedAt(Instant.now().minus(Duration.ofMinutes(10)));
    siblingPush.setLockedBy("dead-worker");
    jobs.save(siblingPush);

    jobService.recoverStuckJobs(JobQueue.GENERAL, Duration.ofMinutes(5), 10);

    ContractDocumentModel failed = documentOf(contractToken);
    assertThat(failed.getStatus()).isEqualTo(ContractDocumentStatus.FAILED);
    assertThat(failed.getFailureCode()).isEqualTo(ContractDocumentFailureCode.UNKNOWN);

    JobModel rescheduledSibling = jobs.findById(siblingPush.getId()).orElseThrow();
    assertThat(rescheduledSibling.getStatus()).isEqualTo(JobStatus.PENDING);
    assertThat(rescheduledSibling.getAttempts()).isEqualTo(1);
  }

  @Test
  void printsEvenAfterContractWasCancelledOrSoftDeleted() {
    ContractModel contract = contracts.findByToken(contractToken).orElseThrow();
    contract.setStatus(ContractStatus.CANCELLED);
    contracts.save(contract);
    contracts.delete(contract);

    worker.runGeneralCycle();

    ContractDocumentModel ready = documentOf(contractToken);
    assertThat(ready.getStatus()).isEqualTo(ContractDocumentStatus.READY);
    assertThat(ready.getPdfSha256()).hasSize(64);
  }

  @Test
  void lateReadyAfterSixtySecondsNotifiesOnlyTheClient() {
    jdbc.update(
        "update contract_document set created_at = ?",
        java.sql.Timestamp.from(Instant.now().minusSeconds(120)));

    worker.runGeneralCycle();

    var readyNotifications =
        notifications.findAll().stream()
            .filter(n -> n.getType() == NotificationType.CONTRACT_DOCUMENT_READY)
            .toList();
    assertThat(readyNotifications).hasSize(1);
    assertThat(readyNotifications.getFirst().getUserId()).isEqualTo(ana.getUser().getId());
    assertThat(readyNotifications.getFirst().getBody()).isEqualTo("Revise o contrato");
  }

  @Test
  void gaveUpOfAnotherJobTypeLeavesDocumentPendingAndSqlErrorInListenerNeverRollsBackFailedJob()
      throws Exception {
    JobModel pushJob =
        transaction.execute(
            status -> jobService.enqueue(JobType.SEND_PUSH, Map.of("notificationToken", "other")));
    jobService.failPermanently(pushJob.getId(), new RuntimeException("push failed"));

    assertThat(documentOf(contractToken).getStatus()).isEqualTo(ContractDocumentStatus.PENDING);

    ContractDocumentModel doc = documentOf(contractToken);
    JobModel pdfJob =
        jobs.findAll().stream()
            .filter(j -> j.getToken().equals(doc.getRenderJobToken()))
            .findFirst()
            .orElseThrow();
    doThrow(new java.sql.SQLException("simulated lock timeout"))
        .when(failureListener)
        .executeMarkFailed(any(), anyString(), any(), any());

    jobService.failPermanently(pdfJob.getId(), new RuntimeException("boom"));

    assertThat(jobs.findById(pdfJob.getId())).isEmpty();
    assertThat(failedJobs.findByToken(pdfJob.getToken())).isPresent();
    assertThat(documentOf(contractToken).getStatus()).isEqualTo(ContractDocumentStatus.PENDING);
  }

  @Test
  void editingRegistryAfterAcceptanceNeverChangesPrintedSnapshotOrPdf() {
    jdbc.update("update dependent set name = 'Lucas Renamed'");
    jdbc.update("update vehicle set color = 'Azul'");

    worker.runGeneralCycle();

    ContractDocumentModel ready = documentOf(contractToken);
    assertThat(ready.getStatus()).isEqualTo(ContractDocumentStatus.READY);
    assertThat(ready.getTermsSnapshot().items().getFirst().dependentName())
        .isEqualTo("Lucas Souza");
    assertThat(ready.getTermsSnapshot().vehicle().color()).isNotEqualTo("Azul");
  }

  @Test
  void missingDocumentFailsPermanentlyWithoutThrowingOutOfWorker() {
    JobModel orphan =
        transaction.execute(
            status ->
                jobService.enqueue(
                    JobType.GENERATE_CONTRACT_PDF,
                    new GenerateContractPdfJobHandler.Payload("missingcontracttoken00001")));
    worker.runGeneralCycle();

    assertThat(failedJobs.findByToken(orphan.getToken())).isPresent();
    assertThat(failedJobs.findByToken(orphan.getToken()).orElseThrow().isPermanent()).isTrue();
  }

  @Test
  void printingSameSnapshotProducesIdenticalBytesAcrossRuns() {
    ContractDocumentModel doc = documentOf(contractToken);
    String html =
        context
            .getBean(br.com.vanep.contracttemplate.service.ContractTemplateService.class)
            .renderHtml(doc.getTemplate(), doc.getTermsSnapshot());

    byte[] first = pdfService.render(html, doc.getTermsSnapshot().generatedAt());
    byte[] second = pdfService.render(html, doc.getTermsSnapshot().generatedAt());

    assertThat(second).isEqualTo(first);
  }

  private ContractDocumentModel documentOf(String token) {
    return transaction.execute(
        status -> {
          ContractDocumentModel doc = documents.lockByContractToken(token).orElseThrow();
          doc.getTemplate().getVersion();
          return doc;
        });
  }

  private void makePdfJobsDueNow() {
    jdbc.update(
        "update jobs set run_at = ? where type = 'GENERATE_CONTRACT_PDF'",
        java.sql.Timestamp.from(Instant.now().minusSeconds(5)));
  }

  private long contractFileCount() throws IOException {
    Path folder = Path.of(storageRoot, "contract");
    if (!Files.exists(folder)) {
      return 0;
    }
    try (Stream<Path> files = Files.walk(folder)) {
      return files.filter(Files::isRegularFile).count();
    }
  }

  private ListAppender<ILoggingEvent> captureFailureLogs() {
    Logger logger = (Logger) LoggerFactory.getLogger(ContractDocumentFailureListener.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    return appender;
  }
}
