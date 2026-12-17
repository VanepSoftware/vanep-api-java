package br.com.vanep.shared;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.assistant.model.AssistantModel;
import br.com.vanep.assistant.repository.AssistantRepository;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.enums.LinkOrigin;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contract.dto.ContractListItemDTO;
import br.com.vanep.contract.dto.ContractResponseDTO;
import br.com.vanep.contract.enums.ContractMeGroup;
import br.com.vanep.contract.enums.ContractSituation;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractAdminFilter;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contract.service.ContractMeService;
import br.com.vanep.contract.service.ContractService;
import br.com.vanep.contractdocument.enums.ContractDocumentFailureCode;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.enums.SignatureStatus;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.model.TermsSnapshotFixtures;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contracttemplate.model.ContractTemplateModel;
import br.com.vanep.contracttemplate.repository.ContractTemplateRepository;
import br.com.vanep.contracttemplate.service.PublishedContractTemplates;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.drivercnh.model.DriverCnhModel;
import br.com.vanep.drivercnh.repository.DriverCnhRepository;
import br.com.vanep.driverdocument.enums.DriverDocumentType;
import br.com.vanep.driverdocument.model.DriverDocumentModel;
import br.com.vanep.driverdocument.repository.DriverDocumentRepository;
import br.com.vanep.media.enums.MediaVisibility;
import br.com.vanep.media.enums.StorageProvider;
import br.com.vanep.media.model.MediaFileModel;
import br.com.vanep.media.repository.MediaFileRepository;
import br.com.vanep.schedule.dto.ScheduleSlotRequestDTO;
import br.com.vanep.schedule.service.ScheduleService;
import br.com.vanep.shared.document.enums.DocumentStatus;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import br.com.vanep.vehicle.model.VehicleModel;
import br.com.vanep.vehicle.repository.VehicleRepository;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestReporter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class NPlusOneRepositoryAuditTest {

  @Autowired private EntityManagerFactory entityManagerFactory;
  @Autowired private VehicleRepository vehicles;
  @Autowired private DriverDocumentRepository documents;
  @Autowired private DriverCnhRepository cnhs;
  @Autowired private AssistantRepository assistants;
  @Autowired private ContractRepository contracts;
  @Autowired private ContractService contractService;
  @Autowired private ContractMeService contractMeService;
  @Autowired private ScheduleService schedules;
  @Autowired private ContractDocumentRepository contractDocuments;
  @Autowired private ContractTemplateRepository contractTemplates;
  @Autowired private ClientDriverRepository links;
  @Autowired private DriverRepository drivers;
  @Autowired private ClientRepository clients;
  @Autowired private UserRepository users;
  @Autowired private MediaFileRepository media;
  @Autowired private PlatformTransactionManager transactionManager;

  private DriverModel driver;
  private ClientDriverModel link;
  private TransactionTemplate readOnly;

  @BeforeEach
  void setUp() {
    readOnly = new TransactionTemplate(transactionManager);
    readOnly.setReadOnly(true);
    UserModel driverUser = saveUser("driver@vanep.com", UserType.DRIVER, "driver-user");
    driver = new DriverModel();
    driver.setUser(driverUser);
    driver = drivers.save(driver);

    UserModel clientUser = saveUser("client@vanep.com", UserType.CLIENT, "client-user");
    ClientModel client = new ClientModel();
    client.setUser(clientUser);
    client = clients.save(client);

    link = new ClientDriverModel();
    link.setClient(client);
    link.setDriver(driver);
    link.setOrigin(LinkOrigin.CLIENT_SEARCH);
    link = links.save(link);
  }

  @Test
  void listQueriesDoNotGrowWithRowCount(TestReporter reporter) {
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    List<String> hotspots = new ArrayList<>();

    recordHotspot(
        counter,
        hotspots,
        "VehicleRepository.findByDriverId (touch driver.user + 3 photos)",
        () -> createVehicle(0),
        () -> touchVehicles(vehicles.findByDriverId(driver.getId())),
        () -> {
          createVehicle(1);
          createVehicle(2);
          createVehicle(3);
        },
        reporter);

    recordHotspot(
        counter,
        hotspots,
        "DriverDocumentRepository.findByDriverIdAndSupersededAtIsNull (touch driver.user + file + reviewer)",
        () -> createDocument(0),
        () -> touchDocuments(documents.findByDriverIdAndSupersededAtIsNull(driver.getId())),
        () -> {
          createDocument(1);
          createDocument(2);
          createDocument(3);
        },
        reporter);

    recordHotspot(
        counter,
        hotspots,
        "DriverCnhRepository.findByDriverIdAndSupersededAtIsNull (touch driver.user)",
        () -> createCnh(0),
        () -> touchCnhs(cnhs.findByDriverIdAndSupersededAtIsNull(driver.getId())),
        () -> {
          createCnh(1);
          createCnh(2);
          createCnh(3);
        },
        reporter);

    recordHotspot(
        counter,
        hotspots,
        "VehicleRepository.findByDriverIdInAndActiveTrueOrderByCreatedAtAscIdAsc (touch driver.user + photos)",
        () -> {},
        () ->
            touchVehicles(
                vehicles.findByDriverIdInAndActiveTrueOrderByCreatedAtAscIdAsc(
                    List.of(driver.getId()))),
        () -> {
          createVehicle(4);
          createVehicle(5);
          createVehicle(6);
        },
        reporter);

    recordHotspot(
        counter,
        hotspots,
        "DriverDocumentRepository.findByDriverIdInAndSupersededAtIsNull (touch driver.user + file + reviewer)",
        () -> {},
        () ->
            touchDocuments(
                documents.findByDriverIdInAndSupersededAtIsNull(List.of(driver.getId()))),
        () -> {
          createDocument(20);
          createDocument(21);
          createDocument(22);
        },
        reporter);

    recordHotspot(
        counter,
        hotspots,
        "DriverCnhRepository.findByDriverIdInAndSupersededAtIsNull (touch driver.user)",
        () -> {},
        () -> touchCnhs(cnhs.findByDriverIdInAndSupersededAtIsNull(List.of(driver.getId()))),
        () -> {
          createCnh(4);
          createCnh(5);
          createCnh(6);
        },
        reporter);

    recordHotspot(
        counter,
        hotspots,
        "DriverDocumentRepository.findFiltered by driver (touch driver.user + file + reviewer)",
        () -> {},
        () ->
            touchDocumentPage(
                documents.findFiltered(driver.getId(), null, null, PageRequest.of(0, 2))),
        () -> {
          createDocument(4);
          createDocument(5);
          createDocument(6);
        },
        reporter);

    recordHotspot(
        counter,
        hotspots,
        "DriverDocumentRepository.findFiltered — admin, one driver per row",
        () -> createDocumentForNewDriver(0),
        () -> touchDocumentPage(documents.findFiltered(null, null, null, PageRequest.of(0, 2))),
        () -> {
          createDocumentForNewDriver(1);
          createDocumentForNewDriver(2);
          createDocumentForNewDriver(3);
        },
        reporter);

    recordHotspot(
        counter,
        hotspots,
        "DriverDocumentRepository.findFiltered by type (page smaller than the total)",
        () -> {
          createDocumentOfType(10, DriverDocumentType.CRIMINAL_RECORD);
          createDocumentOfType(11, DriverDocumentType.CRIMINAL_RECORD);
        },
        () ->
            touchDocumentPage(
                documents.findFiltered(
                    driver.getId(),
                    DriverDocumentType.CRIMINAL_RECORD,
                    null,
                    PageRequest.of(0, 2))),
        () -> {
          createDocumentOfType(12, DriverDocumentType.CRIMINAL_RECORD);
          createDocumentOfType(13, DriverDocumentType.CRIMINAL_RECORD);
          createDocumentOfType(14, DriverDocumentType.CRIMINAL_RECORD);
        },
        reporter);

    recordHotspot(
        counter,
        hotspots,
        "DriverDocumentRepository.findFiltered by status (page smaller than the total)",
        () -> {},
        () ->
            touchDocumentPage(
                documents.findFiltered(
                    driver.getId(), null, DocumentStatus.PENDING, PageRequest.of(0, 2))),
        () -> {
          createDocument(15);
          createDocument(16);
          createDocument(17);
        },
        reporter);

    recordHotspot(
        counter,
        hotspots,
        "AssistantRepository.findByDriverId (touch user + driver.user + photo)",
        () -> createAssistant(0),
        () -> touchAssistants(assistants.findByDriverId(driver.getId())),
        () -> {
          createAssistant(1);
          createAssistant(2);
          createAssistant(3);
        },
        reporter);

    recordHotspot(
        counter,
        hotspots,
        "ContractRepository.findByClientDriverId (touch link.client.user + link.driver.user)",
        () -> createContract(0),
        () -> touchContracts(contracts.findByClientDriverId(link.getId())),
        () -> {
          createContract(1);
          createContract(2);
          createContract(3);
        },
        reporter);

    List<Long> clientIds = new ArrayList<>();
    recordHotspot(
        counter,
        hotspots,
        "ClientRepository.findTokensByIdIn — admin dependent list, one client per row",
        () -> clientIds.add(createClient(0)),
        () -> clients.findTokensByIdIn(List.copyOf(clientIds)).forEach(row -> row.getToken()),
        () -> {
          clientIds.add(createClient(1));
          clientIds.add(createClient(2));
          clientIds.add(createClient(3));
        },
        reporter);

    List<Long> documentContractIds = new ArrayList<>();
    recordHotspot(
        counter,
        hotspots,
        "ContractDocumentRepository.findByContractIdIn (touch template), one template per row",
        () -> documentContractIds.add(createContractDocument(0)),
        () ->
            contractDocuments
                .findByContractIdIn(List.copyOf(documentContractIds))
                .forEach(document -> document.getTemplate().getVersion()),
        () -> {
          documentContractIds.add(createContractDocument(1));
          documentContractIds.add(createContractDocument(2));
          documentContractIds.add(createContractDocument(3));
        },
        reporter);

    recordHotspot(
        counter,
        hotspots,
        "ContractService.findAll (admin filters, whole response) — one link, parties and document per row",
        () -> {
          createContractDocumentForNewLink(10);
          createContractDocumentForNewLink(11);
          createContractDocumentForNewLink(12);
        },
        () -> touchContractPage(findFailedDocumentContracts()),
        () -> {
          createContractDocumentForNewLink(13);
          createContractDocumentForNewLink(14);
          createContractDocumentForNewLink(15);
        },
        reporter);

    recordHotspot(
        counter,
        hotspots,
        "ContractMeService.findPage (my contracts, whole response) — one client, items with schedule and document per row",
        () -> {
          createMeContract(20);
          createMeContract(21);
          createMeContract(22);
        },
        () -> touchMeContractPage(findPendingContractsOfDriver(), 3),
        () -> {
          createMeContract(23);
          createMeContract(24);
          createMeContract(25);
        },
        reporter);

    hotspots.forEach(hotspot -> reporter.publishEntry("n-plus-one-hotspot", hotspot));

    assertThat(hotspots)
        .as("Listas cuja contagem de statements cresce com o número de linhas (N+1, regra 17)")
        .isEmpty();
  }

  private void recordHotspot(
      SqlStatementCounter counter,
      List<String> hotspots,
      String label,
      Runnable seedFirst,
      Runnable exercise,
      Runnable seedThreeMore,
      TestReporter reporter) {
    seedFirst.run();
    // Inside a read-only transaction, like the services, so lazy associations are touched too.
    Runnable inTransaction = () -> readOnly.executeWithoutResult(status -> exercise.run());
    long before = counter.countStatements(inTransaction);
    seedThreeMore.run();
    long after = counter.countStatements(inTransaction);
    String line = label + " — statements " + before + " → " + after + " after 3 more rows";
    reporter.publishEntry("n-plus-one-probe", line);
    System.out.println("N+1-AUDIT " + line);
    if (after > before) {
      hotspots.add(line);
    }
  }

  private MediaFileModel saveMedia() {
    MediaFileModel file = new MediaFileModel();
    file.setProvider(StorageProvider.LOCAL);
    file.setObjectKey("audit/" + System.nanoTime());
    file.setMimeType("image/jpeg");
    file.setSizeBytes(1L);
    file.setVisibility(MediaVisibility.PRIVATE);
    return media.save(file);
  }

  private UserModel saveUser(String email, UserType type, String name) {
    UserModel user = new UserModel();
    user.setType(type);
    user.setName(name);
    user.setEmail(email);
    user.setDocument("3905334470" + Math.abs(email.hashCode() % 10_000_000));
    user.setVerified(true);
    user.setTermsAcceptedAt(Instant.now());
    return users.save(user);
  }

  private void createVehicle(int index) {
    VehicleModel vehicle = new VehicleModel();
    vehicle.setDriver(driver);
    vehicle.setPlate(String.format("PLT%02dX", index));
    vehicle.setBrand("Brand");
    vehicle.setModel("Model");
    vehicle.setManufactureYear(2020);
    vehicle.setColor("White");
    vehicle.setCapacity(12);
    vehicle.setPhotoFront(saveMedia());
    vehicle.setPhotoSide(saveMedia());
    vehicles.save(vehicle);
  }

  private void createDocument(int index) {
    createDocumentOfType(
        index, DriverDocumentType.values()[index % DriverDocumentType.values().length]);
  }

  private void createDocumentOfType(int index, DriverDocumentType type) {
    DriverDocumentModel document = new DriverDocumentModel();
    document.setDriver(driver);
    document.setDocumentType(type);
    document.setFile(saveMedia());
    document
        .getReview()
        .setReviewedBy(
            saveUser("reviewer" + index + "@vanep.com", UserType.ADMIN, "reviewer-" + index));
    documents.save(document);
  }

  private Long createClient(int index) {
    ClientModel other = new ClientModel();
    other.setUser(saveUser("other" + index + "@vanep.com", UserType.CLIENT, "other-" + index));
    return clients.save(other).getId();
  }

  private void createDocumentForNewDriver(int index) {
    DriverModel owner = new DriverModel();
    owner.setUser(saveUser("owner" + index + "@vanep.com", UserType.DRIVER, "owner-" + index));
    owner = drivers.save(owner);
    DriverDocumentModel document = new DriverDocumentModel();
    document.setDriver(owner);
    document.setDocumentType(DriverDocumentType.values()[0]);
    document.setFile(saveMedia());
    documents.save(document);
  }

  private void createCnh(int index) {
    DriverCnhModel cnh = new DriverCnhModel();
    cnh.setDriver(driver);
    cnh.setRegistrationNumber("0000000000" + index);
    cnh.setCategory("B");
    cnh.setIssueDate(LocalDate.now().minusYears(1));
    cnh.setValidUntil(LocalDate.now().plusYears(2));
    cnhs.save(cnh);
  }

  private void createAssistant(int index) {
    UserModel assistantUser =
        saveUser("assistant" + index + "@vanep.com", UserType.ASSISTANT, "assistant-" + index);
    AssistantModel assistant = new AssistantModel();
    assistant.setDriver(driver);
    assistant.setUser(assistantUser);
    assistant.setPhoto(saveMedia());
    assistants.save(assistant);
  }

  private Long createContractDocument(int index) {
    ContractModel savedContract = createContractReturning(index + 10);
    ContractTemplateModel template = PublishedContractTemplates.contractV1();
    template.setVersion(index + 1);
    ContractDocumentModel document = new ContractDocumentModel();
    document.setContractId(savedContract.getId());
    document.setTemplate(contractTemplates.save(template));
    document.setTermsSnapshot(TermsSnapshotFixtures.oneDependent());
    document.setStatus(ContractDocumentStatus.READY);
    document.setPdfMediaId(1L);
    document.setPdfSha256("a".repeat(64));
    document.setRenderedAt(Instant.now());
    document.setRenderJobToken("audit-job-" + index);
    return contractDocuments.save(document).getContractId();
  }

  private void createContractDocumentForNewLink(int index) {
    DriverModel rowDriver = new DriverModel();
    rowDriver.setUser(
        saveUser("docdriver" + index + "@vanep.com", UserType.DRIVER, "doc-driver-" + index));
    rowDriver = drivers.save(rowDriver);

    ClientModel rowClient = new ClientModel();
    rowClient.setUser(
        saveUser("docclient" + index + "@vanep.com", UserType.CLIENT, "doc-client-" + index));
    rowClient = clients.save(rowClient);

    ClientDriverModel rowLink = new ClientDriverModel();
    rowLink.setClient(rowClient);
    rowLink.setDriver(rowDriver);
    rowLink.setOrigin(LinkOrigin.CLIENT_SEARCH);
    rowLink = links.save(rowLink);

    LocalDate startsOn = LocalDate.now().plusDays(index);
    ContractModel savedContract = new ContractModel();
    savedContract.setClientDriver(rowLink);
    savedContract.setStatus(ContractStatus.AWAITING_SIGNATURES);
    savedContract.setStartsOn(startsOn);
    savedContract.setEndsOn(startsOn.plusMonths(10));
    savedContract.setTotalAmount(new BigDecimal("4200.00"));
    savedContract.setInstallments(12);
    savedContract.setDueDay(5);
    savedContract = contracts.save(savedContract);

    ContractTemplateModel template = PublishedContractTemplates.contractV1();
    template.setVersion(100 + index);
    ContractDocumentModel document = new ContractDocumentModel();
    document.setContractId(savedContract.getId());
    document.setTemplate(contractTemplates.save(template));
    document.setTermsSnapshot(TermsSnapshotFixtures.oneDependent());
    document.setStatus(ContractDocumentStatus.FAILED);
    document.setFailureCode(ContractDocumentFailureCode.RENDER_FAILED);
    document.setFailedAt(Instant.now());
    document.setRenderJobToken("audit-failed-job-" + index);
    contractDocuments.save(document);
  }

  // The driver's turn, with two items that each have a schedule: the list must not load them.
  private void createMeContract(int index) {
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(status -> saveMeContract(index));
  }

  private void saveMeContract(int index) {
    ClientModel rowClient = new ClientModel();
    rowClient.setUser(
        saveUser("meclient" + index + "@vanep.com", UserType.CLIENT, "me-client-" + index));
    rowClient = clients.save(rowClient);

    ClientDriverModel rowLink = new ClientDriverModel();
    rowLink.setClient(rowClient);
    rowLink.setDriver(driver);
    rowLink.setOrigin(LinkOrigin.CLIENT_SEARCH);
    rowLink = links.save(rowLink);

    LocalDate startsOn = LocalDate.now().plusDays(index);
    ContractModel meContract = new ContractModel();
    meContract.setClientDriver(rowLink);
    meContract.setStatus(ContractStatus.AWAITING_SIGNATURES);
    meContract.setStartsOn(startsOn);
    meContract.setEndsOn(startsOn.plusMonths(10));
    meContract.setTotalAmount(new BigDecimal("4200.00"));
    meContract.setInstallments(12);
    meContract.setDueDay(5);
    meContract.addItem(createContractItem("Lucas " + index));
    meContract.addItem(createContractItem("Bia " + index));
    meContract = contracts.save(meContract);

    ContractTemplateModel template = PublishedContractTemplates.contractV1();
    template.setVersion(200 + index);
    ContractDocumentModel document = new ContractDocumentModel();
    document.setContractId(meContract.getId());
    document.setTemplate(contractTemplates.save(template));
    document.setTermsSnapshot(TermsSnapshotFixtures.oneDependent());
    document.setStatus(ContractDocumentStatus.READY);
    document.setRenderJobToken("audit-me-job-" + index);
    document.setSignatureSentAt(Instant.now().minusSeconds(3_600));
    document.setSignatureClientSignedAt(Instant.now().minusSeconds(1_800));
    contractDocuments.save(document);
  }

  private ContractItemModel createContractItem(String dependentName) {
    ContractItemModel item = new ContractItemModel();
    item.setDependentId(1L);
    item.setSchoolId(1L);
    item.setPickupCityId(1L);
    item.setPickupStreet("Rua das Flores");
    item.setSnapshot(
        new ContractItemModel.Snapshot(
            ContractItemModel.Snapshot.CURRENT_VERSION,
            new ContractItemModel.Snapshot.Dependent(dependentName, LocalDate.of(2018, 3, 4)),
            new ContractItemModel.Snapshot.School("Escola"),
            new ContractItemModel.Snapshot.Pickup("Campinas", "SP")));
    item.setSchedule(
        schedules.create(
            List.of(
                new ScheduleSlotRequestDTO(
                    DayOfWeek.MONDAY,
                    RouteLeg.OUTBOUND,
                    OperationShift.MORNING,
                    LocalTime.of(6, 40)),
                new ScheduleSlotRequestDTO(
                    DayOfWeek.TUESDAY,
                    RouteLeg.RETURN,
                    OperationShift.AFTERNOON,
                    LocalTime.of(13, 10)))));
    return item;
  }

  private void createContract(int index) {
    createContractReturning(index);
  }

  private ContractModel createContractReturning(int dayOffset) {
    return createContractWithStatus(ContractStatus.AWAITING_SIGNATURES, dayOffset);
  }

  private ContractModel createContractWithStatus(ContractStatus status, int dayOffset) {
    LocalDate startsOn = LocalDate.now().plusDays(dayOffset);
    ContractModel contract = new ContractModel();
    contract.setClientDriver(link);
    contract.setStatus(status);
    contract.setStartsOn(startsOn);
    contract.setEndsOn(startsOn.plusMonths(10));
    contract.setTotalAmount(new BigDecimal("4200.00"));
    contract.setInstallments(12);
    contract.setDueDay(5);
    return contracts.save(contract);
  }

  private static void touchVehicles(List<VehicleModel> rows) {
    rows.forEach(
        vehicle -> {
          vehicle.getDriver().getUser().getEmail();
          if (vehicle.getPhotoFront() != null) {
            vehicle.getPhotoFront().getToken();
          }
          if (vehicle.getPhotoSide() != null) {
            vehicle.getPhotoSide().getToken();
          }
        });
  }

  private static void touchDocumentPage(Page<DriverDocumentModel> page) {
    assertThat(page.getContent()).hasSize(2);
    assertThat(page.getTotalElements()).isGreaterThan(page.getContent().size());
    assertThat(page.getContent()).extracting(DriverDocumentModel::getToken).doesNotHaveDuplicates();
    touchDocuments(page.getContent());
  }

  private static void touchDocuments(List<DriverDocumentModel> rows) {
    rows.forEach(
        document -> {
          document.getDriver().getUser().getEmail();
          if (document.getFile() != null) {
            document.getFile().getToken();
          }
          if (document.getReview().getReviewedBy() != null) {
            document.getReview().getReviewedBy().getEmail();
          }
        });
  }

  private static void touchCnhs(List<DriverCnhModel> rows) {
    rows.forEach(cnh -> cnh.getDriver().getUser().getEmail());
  }

  private static void touchAssistants(List<AssistantModel> rows) {
    rows.forEach(
        assistant -> {
          assistant.getUser().getEmail();
          assistant.getDriver().getUser().getEmail();
          if (assistant.getPhoto() != null) {
            assistant.getPhoto().getToken();
          }
        });
  }

  private Page<ContractResponseDTO> findFailedDocumentContracts() {
    ContractAdminFilter filter =
        new ContractAdminFilter(
            Set.of(ContractSituation.DOCUMENT_FAILED),
            false,
            "doc-client",
            null,
            null,
            ContractDocumentStatus.FAILED);
    return contractService.findAll(filter, PageRequest.of(0, 2), true);
  }

  private Page<ContractListItemDTO> findPendingContractsOfDriver() {
    return contractMeService.findPage(
        driver.getUser().getToken(), ContractMeGroup.PENDING, "me-client", PageRequest.of(0, 50));
  }

  private static void touchMeContractPage(Page<ContractListItemDTO> page, int minimumRows) {
    assertThat(page.getContent()).hasSizeGreaterThanOrEqualTo(minimumRows);
    assertThat(page.getContent()).extracting(ContractListItemDTO::token).doesNotHaveDuplicates();
    assertThat(page.getContent())
        .allSatisfy(
            contract -> {
              assertThat(contract.clientName()).startsWith("me-client");
              assertThat(contract.dependentNames()).hasSize(2);
              assertThat(contract.signature().status()).isEqualTo(SignatureStatus.AWAITING_DRIVER);
            });
  }

  private static void touchContractPage(Page<ContractResponseDTO> page) {
    assertThat(page.getContent()).hasSize(2);
    assertThat(page.getTotalElements()).isGreaterThan(page.getContent().size());
    assertThat(page.getContent()).extracting(ContractResponseDTO::token).doesNotHaveDuplicates();
    assertThat(page.getContent())
        .allSatisfy(
            contract -> {
              assertThat(contract.situation()).isEqualTo(ContractSituation.DOCUMENT_FAILED);
              assertThat(contract.clientName()).startsWith("doc-client");
              assertThat(contract.document()).isNotNull();
            });
  }

  private static void touchContracts(List<ContractModel> rows) {
    rows.forEach(
        contract -> {
          contract.getClientDriver().getClient().getUser().getEmail();
          contract.getClientDriver().getDriver().getUser().getEmail();
        });
  }
}
