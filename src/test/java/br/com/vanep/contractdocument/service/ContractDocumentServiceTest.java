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
import br.com.vanep.contractdocument.dto.ContractPartiesDTO;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.handler.GenerateContractPdfJobHandler;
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
import br.com.vanep.job.service.JobService;
import br.com.vanep.shared.document.enums.DocumentStatus;
import br.com.vanep.user.model.UserModel;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ContractDocumentServiceTest {

  private static final Instant NOW = Instant.parse("2027-01-10T15:20:01Z");

  @Mock private ContractTemplateService templates;
  @Mock private ContractDocumentRepository documents;
  @Mock private AddressRepository addresses;
  @Mock private DriverCnhRepository cnhs;
  @Mock private ContractTermsSnapshotMapper snapshotMapper;
  @Mock private JobService jobs;

  private ContractDocumentService service;
  private ContractModel contract;
  private ContractTemplateModel template;
  private TermsSnapshot snapshot;

  @BeforeEach
  void setUp() {
    Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    service =
        new ContractDocumentService(
            templates, documents, addresses, cnhs, snapshotMapper, jobs, clock);
    contract = contract();
    template = new ContractTemplateModel();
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
