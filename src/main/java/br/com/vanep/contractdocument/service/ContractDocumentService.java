package br.com.vanep.contractdocument.service;

import br.com.vanep.address.model.AddressModel;
import br.com.vanep.address.repository.AddressRepository;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contract.dto.ContractGenerationRequestDTO;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.dto.ContractDocumentResponseDTO;
import br.com.vanep.contractdocument.dto.ContractPartiesDTO;
import br.com.vanep.contractdocument.dto.ContractPdfDTO;
import br.com.vanep.contractdocument.dto.ContractSummaryResponseDTO;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.handler.GenerateContractPdfJobHandler;
import br.com.vanep.contractdocument.mapper.ContractSummaryMapper;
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
import br.com.vanep.job.service.FailedJobService;
import br.com.vanep.job.service.JobService;
import br.com.vanep.media.service.MediaFileService;
import br.com.vanep.shared.document.enums.DocumentStatus;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.user.model.UserModel;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ContractDocumentService {

  private final ContractTemplateService templates;
  private final MediaFileService mediaFiles;
  private final ContractDocumentRepository documents;
  private final AddressRepository addresses;
  private final DriverCnhRepository cnhs;
  private final ContractTermsSnapshotMapper snapshotMapper;
  private final ContractSummaryMapper summaryMapper;
  private final ContractRepository contracts;
  private final JobService jobs;
  private final FailedJobService failedJobs;
  private final Clock clock;

  public ContractDocumentService(
      ContractTemplateService templates,
      MediaFileService mediaFiles,
      ContractDocumentRepository documents,
      AddressRepository addresses,
      DriverCnhRepository cnhs,
      ContractTermsSnapshotMapper snapshotMapper,
      ContractSummaryMapper summaryMapper,
      ContractRepository contracts,
      JobService jobs,
      FailedJobService failedJobs,
      Clock clock) {
    this.templates = templates;
    this.mediaFiles = mediaFiles;
    this.documents = documents;
    this.addresses = addresses;
    this.cnhs = cnhs;
    this.snapshotMapper = snapshotMapper;
    this.summaryMapper = summaryMapper;
    this.contracts = contracts;
    this.jobs = jobs;
    this.failedJobs = failedJobs;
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

  @Transactional(readOnly = true)
  public ContractPdfDTO findPdf(String contractToken) {
    ContractDocumentModel document = requireDocument(contractToken);
    if (document.getStatus() != ContractDocumentStatus.READY) {
      throw ApiProblemException.conflict("contract.document.not_ready");
    }
    return new ContractPdfDTO(
        mediaFiles.requireById(document.getPdfMediaId()),
        pdfFileNameOf(document.getTermsSnapshot()));
  }

  @Transactional(readOnly = true)
  public ContractPdfDTO findSignedPdf(String contractToken) {
    ContractModel contract =
        contracts
            .findByToken(contractToken)
            .orElseThrow(() -> ApiProblemException.notFound("contract.not_found"));
    ContractDocumentModel document =
        documents
            .findByContractId(contract.getId())
            .orElseThrow(() -> ApiProblemException.notFound("contract.document.not_found"));
    if (contract.getStatus() == ContractStatus.CANCELLED
        || document.getSignedPdfMediaId() == null) {
      throw ApiProblemException.conflict("contract.signature.not_signed");
    }
    return new ContractPdfDTO(
        mediaFiles.requireById(document.getSignedPdfMediaId()),
        pdfFileNameOf(document.getTermsSnapshot()).replaceFirst("\\.pdf$", "-assinado.pdf"));
  }

  // A name the family recognizes and any phone opens: contrato-maria-silva-carlos-ribeiro-2027.pdf
  static String pdfFileNameOf(TermsSnapshot snapshot) {
    return "contrato-%s-%s-%d.pdf"
        .formatted(
            shortNameOf(snapshot.client().name()),
            shortNameOf(snapshot.driver().name()),
            snapshot.terms().startsOn().getYear());
  }

  static String shortNameOf(String fullName) {
    if (fullName == null) {
      return "parte";
    }
    String normalized =
        Normalizer.normalize(fullName, Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", " ")
            .strip();
    if (normalized.isEmpty()) {
      return "parte";
    }
    String[] words = normalized.split(" ");
    return words.length == 1 ? words[0] : words[0] + "-" + words[words.length - 1];
  }

  @Transactional(readOnly = true)
  public ContractSummaryResponseDTO findSummary(String contractToken) {
    return summaryMapper.toResponse(requireDocument(contractToken));
  }

  @Transactional
  public ContractDocumentResponseDTO retry(String contractToken) {
    contracts
        .findByToken(contractToken)
        .orElseThrow(() -> ApiProblemException.notFound("contract.not_found"));
    ContractDocumentModel document =
        documents
            .lockByContractToken(contractToken)
            .orElseThrow(() -> ApiProblemException.notFound("contract.document.not_found"));
    if (document.getStatus() == ContractDocumentStatus.READY) {
      throw ApiProblemException.conflict("contract.document.already_ready");
    }
    if (document.getStatus() == ContractDocumentStatus.PENDING) {
      throw ApiProblemException.conflict("contract.document.render_in_progress");
    }
    // Read lazy template and snapshot before markPending clears the persistence context.
    ContractTemplateType templateType = document.getTemplate().getContractType();
    Integer templateVersion = document.getTemplate().getVersion();
    Instant generatedAt = document.getTermsSnapshot().generatedAt();

    JobModel queued = replayOrEnqueue(document.getRenderJobToken(), contractToken);
    if (documents.markPending(document.getId(), queued.getToken(), clock.instant()) == 0) {
      throw ApiProblemException.conflict("contract.document.render_in_progress");
    }
    return new ContractDocumentResponseDTO(
        ContractDocumentStatus.PENDING,
        templateType,
        templateVersion,
        null,
        generatedAt,
        null,
        null);
  }

  @Transactional(readOnly = true)
  public void ensureReadyForSigning(Long contractId) {
    documents
        .findByContractId(contractId)
        .ifPresent(
            document -> {
              if (document.getStatus() != ContractDocumentStatus.READY) {
                throw ApiProblemException.conflict("contract.document.not_ready");
              }
            });
  }

  @Transactional(readOnly = true)
  public Map<Long, ContractDocumentModel> findByContractIdIn(Collection<Long> contractIds) {
    if (contractIds.isEmpty()) {
      return Map.of();
    }
    return documents.findByContractIdIn(contractIds).stream()
        .collect(Collectors.toMap(document -> document.getContractId(), document -> document));
  }

  JobModel replayOrEnqueue(String renderJobToken, String contractToken) {
    try {
      return failedJobs
          .replayNow(renderJobToken)
          .orElseGet(
              () ->
                  jobs.enqueue(
                      JobType.GENERATE_CONTRACT_PDF,
                      new GenerateContractPdfJobHandler.Payload(contractToken)));
    } catch (DataIntegrityViolationException alreadyQueued) {
      throw ApiProblemException.conflict("contract.document.render_in_progress");
    }
  }

  ContractDocumentModel requireDocument(String contractToken) {
    ContractModel contract =
        contracts
            .findByToken(contractToken)
            .orElseThrow(() -> ApiProblemException.notFound("contract.not_found"));
    return documents
        .findByContractId(contract.getId())
        .orElseThrow(() -> ApiProblemException.notFound("contract.document.not_found"));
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

  @Nullable String approvedCnhCategoryOf(DriverModel driver) {
    return cnhs.findByDriverIdAndSupersededAtIsNull(driver.getId()).stream()
        .filter(cnh -> cnh.getReview().getStatus() == DocumentStatus.APPROVED)
        .map(cnh -> cnh.getCategory())
        .findFirst()
        .orElse(null);
  }
}
