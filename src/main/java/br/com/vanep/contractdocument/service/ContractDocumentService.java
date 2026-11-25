package br.com.vanep.contractdocument.service;

import br.com.vanep.address.model.AddressModel;
import br.com.vanep.address.repository.AddressRepository;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contract.dto.ContractGenerationRequestDTO;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contractdocument.dto.ContractPartiesDTO;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.handler.GenerateContractPdfJobHandler;
import br.com.vanep.contractdocument.mapper.ContractTermsSnapshotMapper;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.model.ContractDocumentModel.TermsSnapshot;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contracttemplate.enums.ContractTemplateType;
import br.com.vanep.contracttemplate.model.ContractTemplateModel;
import br.com.vanep.contracttemplate.service.ContractTemplateService;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.drivercnh.repository.DriverCnhRepository;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.model.JobModel;
import br.com.vanep.job.service.JobService;
import br.com.vanep.shared.document.enums.DocumentStatus;
import br.com.vanep.user.model.UserModel;
import java.time.Clock;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ContractDocumentService {

  private final ContractTemplateService templates;
  private final ContractDocumentRepository documents;
  private final AddressRepository addresses;
  private final DriverCnhRepository cnhs;
  private final ContractTermsSnapshotMapper snapshotMapper;
  private final JobService jobs;
  private final Clock clock;

  public ContractDocumentService(
      ContractTemplateService templates,
      ContractDocumentRepository documents,
      AddressRepository addresses,
      DriverCnhRepository cnhs,
      ContractTermsSnapshotMapper snapshotMapper,
      JobService jobs,
      Clock clock) {
    this.templates = templates;
    this.documents = documents;
    this.addresses = addresses;
    this.cnhs = cnhs;
    this.snapshotMapper = snapshotMapper;
    this.jobs = jobs;
    this.clock = clock;
  }

  // Transactional outbox: the proof (snapshot and template version) commits with the acceptance
  // along with the printing job, so PDF rendering never blocks or undoes an acceptance.
  @Transactional(propagation = Propagation.MANDATORY)
  public ContractDocumentModel createPending(
      ContractModel contract, ContractGenerationRequestDTO request) {
    TermsSnapshot snapshot =
        snapshotMapper.toSnapshot(
            contract, partiesOf(contract.getClientDriver()), request, clock.instant());
    ContractTemplateModel template = templates.findPublished(ContractTemplateType.CONTRACT);
    templates.ensureUnchanged(template);

    JobModel job =
        jobs.enqueue(
            JobType.GENERATE_CONTRACT_PDF,
            new GenerateContractPdfJobHandler.Payload(contract.getToken()));

    ContractDocumentModel document = new ContractDocumentModel();
    document.setContractId(contract.getId());
    document.setTemplate(template);
    document.setTermsSnapshot(snapshot);
    document.setStatus(ContractDocumentStatus.PENDING);
    document.setRenderJobToken(job.getToken());
    return documents.save(document);
  }

  ContractPartiesDTO partiesOf(ClientDriverModel link) {
    UserModel client = link.getClient().getUser();
    DriverModel driver = link.getDriver();
    Map<Long, AddressModel> personalAddresses =
        addresses
            .findAllById(
                Stream.of(client.getAddressId(), driver.getUser().getAddressId())
                    .filter(id -> id != null)
                    .toList())
            .stream()
            .collect(Collectors.toMap(address -> address.getId(), address -> address));
    return new ContractPartiesDTO(
        client,
        requireAddressOf(client, personalAddresses),
        driver,
        requireAddressOf(driver.getUser(), personalAddresses),
        approvedCnhCategoryOf(driver));
  }

  // The acceptance checked both addresses; one cleared since then fails the generation.
  AddressModel requireAddressOf(UserModel user, Map<Long, AddressModel> personalAddresses) {
    AddressModel address =
        user.getAddressId() == null ? null : personalAddresses.get(user.getAddressId());
    if (address == null) {
      throw new IllegalStateException("A party of the contract has no personal address");
    }
    return address;
  }

  String approvedCnhCategoryOf(DriverModel driver) {
    return cnhs.findByDriverIdAndSupersededAtIsNull(driver.getId()).stream()
        .filter(cnh -> cnh.getReview().getStatus() == DocumentStatus.APPROVED)
        .map(cnh -> cnh.getCategory())
        .findFirst()
        .orElse(null);
  }
}
