package br.com.vanep.contractdocument.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import br.com.vanep.address.model.AddressModel;
import br.com.vanep.address.repository.AddressRepository;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.dto.ContractDocumentResponseDTO;
import br.com.vanep.contractdocument.dto.ContractPartiesDTO;
import br.com.vanep.contractdocument.dto.ContractPdfDTO;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.handler.GenerateContractPdfJobHandler;
import br.com.vanep.contractdocument.mapper.ContractSummaryMapper;
import br.com.vanep.contractdocument.mapper.ContractTermsSnapshotMapper;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.model.ContractDocumentModel.TermsSnapshot;
import br.com.vanep.contractdocument.model.TermsSnapshotFixtures;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contracttemplate.enums.ContractTemplateType;
import br.com.vanep.contracttemplate.exception.ContractTemplateChangedException;
import br.com.vanep.contracttemplate.model.ContractTemplateModel;
import br.com.vanep.contracttemplate.service.ContractTemplateService;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.drivercnh.model.DriverCnhModel;
import br.com.vanep.drivercnh.repository.DriverCnhRepository;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.model.JobModel;
import br.com.vanep.job.service.FailedJobService;
import br.com.vanep.job.service.JobService;
import br.com.vanep.media.model.MediaFileModel;
import br.com.vanep.media.service.MediaFileService;
import br.com.vanep.shared.document.enums.DocumentStatus;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.user.model.UserModel;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ContractDocumentServiceTest {

  private static final Instant NOW = Instant.parse("2027-01-10T15:20:01Z");

  @Mock private ContractTemplateService templates;
  @Mock private MediaFileService mediaFiles;
  @Mock private ContractDocumentRepository documents;
  @Mock private AddressRepository addresses;
  @Mock private DriverCnhRepository cnhs;
  @Mock private ContractTermsSnapshotMapper snapshotMapper;
  @Mock private ContractSummaryMapper summaryMapper;
  @Mock private ContractRepository contracts;
  @Mock private JobService jobs;
  @Mock private FailedJobService failedJobs;

  private ContractDocumentService service;
  private ContractModel contract;
  private ContractTemplateModel template;
  private TermsSnapshot snapshot;

  @BeforeEach
  void setUp() {
    Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    service =
        new ContractDocumentService(
            templates,
            mediaFiles,
            documents,
            addresses,
            cnhs,
            snapshotMapper,
            summaryMapper,
            contracts,
            jobs,
            failedJobs,
            clock);
    contract = contract();
    template = new ContractTemplateModel();
    template.setContractType(ContractTemplateType.CONTRACT);
    template.setVersion(1);
    snapshot = TermsSnapshotFixtures.oneDependent();
    when(snapshotMapper.toSnapshot(eq(contract), any(), any(), eq(NOW))).thenReturn(snapshot);
    when(templates.findPublished(ContractTemplateType.CONTRACT)).thenReturn(template);
    JobModel queuedJob = new JobModel();
    queuedJob.setToken("render-job-token");
    when(jobs.enqueue(
            eq(JobType.GENERATE_CONTRACT_PDF),
            eq(new GenerateContractPdfJobHandler.Payload("contract-token"))))
        .thenReturn(queuedJob);
    when(documents.save(any())).thenAnswer(call -> call.getArgument(0));
    when(addresses.findAllById(List.of(41L, 42L)))
        .thenReturn(List.of(address(41L, "Rua das Acácias"), address(42L, "Rua dos Ipês")));
    when(contracts.findByToken("contract-token")).thenReturn(Optional.of(contract));
  }

  @Test
  void namesThePdfAfterThePartiesFirstAndLastNamesAndTheStartYear() {
    TermsSnapshot base = TermsSnapshotFixtures.oneDependent();
    TermsSnapshot.Client client = base.client();
    TermsSnapshot customSnapshot =
        new TermsSnapshot(
            base.version(),
            base.contractToken(),
            new TermsSnapshot.Client(
                "Maria da Conceição  Silva", client.cpf(), client.email(), null, client.address()),
            base.driver(),
            base.vehicle(),
            base.credentials(),
            base.items(),
            base.terms(),
            base.proposal(),
            base.consent(),
            base.generatedAt());

    assertThat(ContractDocumentService.pdfFileNameOf(customSnapshot))
        .isEqualTo("contrato-maria-silva-carlos-ribeiro-2027.pdf");
    assertThat(ContractDocumentService.shortNameOf("Joana")).isEqualTo("joana");
    assertThat(ContractDocumentService.shortNameOf("João D'Ávila-Içá")).isEqualTo("joao-ica");
    assertThat(ContractDocumentService.shortNameOf("---")).isEqualTo("parte");
    assertThat(ContractDocumentService.shortNameOf(null)).isEqualTo("parte");
  }

  @Test
  void createsPendingDocumentAndEnqueuesPdfPrintingWithoutRendering() {
    ContractDocumentModel document = service.createPending(contract, null);

    assertThat(document.getContractId()).isEqualTo(30L);
    assertThat(document.getTemplate()).isSameAs(template);
    assertThat(document.getTermsSnapshot()).isSameAs(snapshot);
    assertThat(document.getStatus()).isEqualTo(ContractDocumentStatus.PENDING);
    assertThat(document.getRenderJobToken()).isEqualTo("render-job-token");
    assertThat(document.getPdfMediaId()).isNull();
    assertThat(document.getPdfSha256()).isNull();
    assertThat(document.getRenderedAt()).isNull();
    verify(templates).ensureUnchanged(template);
    verify(templates, never()).renderHtml(any(), any());
    verify(jobs)
        .enqueue(
            JobType.GENERATE_CONTRACT_PDF,
            new GenerateContractPdfJobHandler.Payload("contract-token"));
  }

  @Test
  void readsTheApprovedLicenseCategoryAndBothPersonalAddressesInOneQuery() {
    DriverCnhModel pending = cnh("B", DocumentStatus.PENDING);
    DriverCnhModel approved = cnh("D", DocumentStatus.APPROVED);
    when(cnhs.findByDriverIdAndSupersededAtIsNull(2L)).thenReturn(List.of(pending, approved));
    ArgumentCaptor<ContractPartiesDTO> parties = ArgumentCaptor.forClass(ContractPartiesDTO.class);

    service.createPending(contract, null);

    verify(snapshotMapper).toSnapshot(eq(contract), parties.capture(), any(), eq(NOW));
    assertThat(parties.getValue().cnhCategory()).isEqualTo("D");
    assertThat(parties.getValue().clientAddress().getStreet()).isEqualTo("Rua das Acácias");
    assertThat(parties.getValue().driverAddress().getStreet()).isEqualTo("Rua dos Ipês");
  }

  @Test
  void aTamperedPublishedTemplateRefusesToCreateDocumentOrEnqueueJob() {
    doThrow(new ContractTemplateChangedException(ContractTemplateType.CONTRACT, 1))
        .when(templates)
        .ensureUnchanged(template);

    assertThatThrownBy(() -> service.createPending(contract, null))
        .isInstanceOf(ContractTemplateChangedException.class);
    verify(jobs, never()).enqueue(any(), any());
    verify(documents, never()).save(any());
  }

  @Test
  void aPartyWhoseAddressWasClearedMeanwhileGeneratesNothing() {
    contract.getClientDriver().getDriver().getUser().setAddressId(null);
    when(addresses.findAllById(List.of(41L))).thenReturn(List.of(address(41L, "Rua das Acácias")));

    assertThatThrownBy(() -> service.createPending(contract, null))
        .isInstanceOf(IllegalStateException.class);
    verify(jobs, never()).enqueue(any(), any());
    verify(documents, never()).save(any());
  }

  @Test
  void findPdfReturnsFileWhenReadyAndRejectsPendingOrFailedWithConflict() {
    ContractDocumentModel ready = document(ContractDocumentStatus.READY);
    ready.setPdfMediaId(99L);
    MediaFileModel media = new MediaFileModel();
    when(documents.findByContractId(30L)).thenReturn(Optional.of(ready));
    when(mediaFiles.requireById(99L)).thenReturn(media);

    ContractPdfDTO pdf = service.findPdf("contract-token");
    assertThat(pdf.file()).isSameAs(media);
    assertThat(pdf.fileName()).isEqualTo("contrato-maria-conceicao-carlos-ribeiro-2027.pdf");

    for (ContractDocumentStatus status :
        List.of(ContractDocumentStatus.PENDING, ContractDocumentStatus.FAILED)) {
      when(documents.findByContractId(30L)).thenReturn(Optional.of(document(status)));
      assertConflict(() -> service.findPdf("contract-token"), "contract.document.not_ready");
    }
  }

  @Test
  void ensureReadyForSigningRejectsPendingAndFailedAndAllowsReadyOrAbsent() {
    when(documents.findByContractId(30L)).thenReturn(Optional.empty());
    service.ensureReadyForSigning(30L);

    when(documents.findByContractId(30L))
        .thenReturn(Optional.of(document(ContractDocumentStatus.READY)));
    service.ensureReadyForSigning(30L);

    for (ContractDocumentStatus status :
        List.of(ContractDocumentStatus.PENDING, ContractDocumentStatus.FAILED)) {
      when(documents.findByContractId(30L)).thenReturn(Optional.of(document(status)));
      assertConflict(() -> service.ensureReadyForSigning(30L), "contract.document.not_ready");
    }
  }

  @Test
  void toResponseExposesPdfHashOnlyWhenReady() {
    ContractDocumentModel pending = document(ContractDocumentStatus.PENDING);
    pending.setPdfSha256("a".repeat(64));
    assertThat(service.toResponse(pending).status()).isEqualTo(ContractDocumentStatus.PENDING);
    assertThat(service.toResponse(pending).pdfSha256()).isNull();

    ContractDocumentModel failed = document(ContractDocumentStatus.FAILED);
    failed.setPdfSha256("a".repeat(64));
    assertThat(service.toResponse(failed).status()).isEqualTo(ContractDocumentStatus.FAILED);
    assertThat(service.toResponse(failed).pdfSha256()).isNull();

    ContractDocumentModel ready = document(ContractDocumentStatus.READY);
    ready.setPdfSha256("a".repeat(64));
    assertThat(service.toResponse(ready).status()).isEqualTo(ContractDocumentStatus.READY);
    assertThat(service.toResponse(ready).pdfSha256()).isEqualTo("a".repeat(64));
  }

  @Test
  void retryReplaysFailedJobAndMarksDocumentPending() {
    ContractDocumentModel failed = document(ContractDocumentStatus.FAILED);
    failed.setId(77L);
    failed.setRenderJobToken("old-job-token");
    JobModel replayed = new JobModel();
    replayed.setToken("old-job-token");
    when(documents.lockByContractToken("contract-token")).thenReturn(Optional.of(failed));
    when(failedJobs.replayNow("old-job-token")).thenReturn(Optional.of(replayed));
    when(documents.markPending(77L, "old-job-token")).thenReturn(1);

    ContractDocumentResponseDTO response = service.retry("contract-token");

    assertThat(response.status()).isEqualTo(ContractDocumentStatus.PENDING);
    assertThat(response.templateType()).isEqualTo(ContractTemplateType.CONTRACT);
    assertThat(response.templateVersion()).isEqualTo(1);
    assertThat(response.pdfSha256()).isNull();
    assertThat(response.generatedAt()).isEqualTo(snapshot.generatedAt());
    verify(failedJobs).replayNow("old-job-token");
    verify(jobs, never()).enqueue(any(), any());
    verify(documents).markPending(77L, "old-job-token");
  }

  @Test
  void retryEnqueuesNewJobWhenFailedJobRowIsAbsent() {
    ContractDocumentModel failed = document(ContractDocumentStatus.FAILED);
    failed.setId(77L);
    failed.setRenderJobToken("gone-job-token");
    when(documents.lockByContractToken("contract-token")).thenReturn(Optional.of(failed));
    when(failedJobs.replayNow("gone-job-token")).thenReturn(Optional.empty());
    when(documents.markPending(77L, "render-job-token")).thenReturn(1);

    ContractDocumentResponseDTO response = service.retry("contract-token");

    assertThat(response.status()).isEqualTo(ContractDocumentStatus.PENDING);
    verify(jobs)
        .enqueue(
            JobType.GENERATE_CONTRACT_PDF,
            new GenerateContractPdfJobHandler.Payload("contract-token"));
    verify(documents).markPending(77L, "render-job-token");
  }

  @Test
  void retryRejectsReadyPendingConcurrentReplayAndMissingDocument() {
    when(documents.lockByContractToken("contract-token"))
        .thenReturn(Optional.of(document(ContractDocumentStatus.READY)));
    assertConflict(() -> service.retry("contract-token"), "contract.document.already_ready");

    when(documents.lockByContractToken("contract-token"))
        .thenReturn(Optional.of(document(ContractDocumentStatus.PENDING)));
    assertConflict(() -> service.retry("contract-token"), "contract.document.render_in_progress");

    ContractDocumentModel failed = document(ContractDocumentStatus.FAILED);
    failed.setId(77L);
    failed.setRenderJobToken("raced-job");
    when(documents.lockByContractToken("contract-token")).thenReturn(Optional.of(failed));
    when(failedJobs.replayNow("raced-job"))
        .thenThrow(new DataIntegrityViolationException("jobs_token_key"));
    assertConflict(() -> service.retry("contract-token"), "contract.document.render_in_progress");

    when(documents.lockByContractToken("contract-token")).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.retry("contract-token"))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            error -> {
              assertThat(error.getStatusCode().value()).isEqualTo(404);
              assertThat(error.getMessageKey()).isEqualTo("contract.document.not_found");
            });
  }

  private void assertConflict(Runnable call, String messageKey) {
    assertThatThrownBy(call::run)
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            error -> {
              assertThat(error.getStatusCode().value()).isEqualTo(409);
              assertThat(error.getMessageKey()).isEqualTo(messageKey);
            });
  }

  private ContractDocumentModel document(ContractDocumentStatus status) {
    ContractDocumentModel document = new ContractDocumentModel();
    document.setContractId(30L);
    document.setTemplate(template);
    document.setTermsSnapshot(snapshot);
    document.setStatus(status);
    document.setRenderJobToken("render-job-token");
    return document;
  }

  private AddressModel address(Long id, String street) {
    AddressModel address = new AddressModel();
    address.setId(id);
    address.setStreet(street);
    return address;
  }

  private DriverCnhModel cnh(String category, DocumentStatus status) {
    DriverCnhModel cnh = new DriverCnhModel();
    cnh.setCategory(category);
    cnh.getReview().setStatus(status);
    return cnh;
  }

  private ContractModel contract() {
    UserModel clientUser = new UserModel();
    clientUser.setName("Maria");
    clientUser.setAddressId(41L);
    ClientModel client = new ClientModel();
    client.setUser(clientUser);
    UserModel driverUser = new UserModel();
    driverUser.setName("Carlos");
    driverUser.setAddressId(42L);
    DriverModel driver = new DriverModel();
    driver.setId(2L);
    driver.setUser(driverUser);
    ClientDriverModel link = new ClientDriverModel();
    link.setClient(client);
    link.setDriver(driver);
    ContractModel model = new ContractModel();
    model.setId(30L);
    model.setToken("contract-token");
    model.setClientDriver(link);
    return model;
  }
}
