package br.com.vanep.shared;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.address.model.AddressModel;
import br.com.vanep.address.repository.AddressRepository;
import br.com.vanep.assistant.model.AssistantModel;
import br.com.vanep.assistant.repository.AssistantRepository;
import br.com.vanep.city.model.CityModel;
import br.com.vanep.city.repository.CityRepository;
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
import br.com.vanep.contract.enums.ContractViewer;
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
import br.com.vanep.country.model.CountryModel;
import br.com.vanep.country.repository.CountryRepository;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.drivercnh.model.DriverCnhModel;
import br.com.vanep.drivercnh.repository.DriverCnhRepository;
import br.com.vanep.driverdocument.enums.DriverDocumentType;
import br.com.vanep.driverdocument.model.DriverDocumentModel;
import br.com.vanep.driverdocument.repository.DriverDocumentRepository;
import br.com.vanep.driverrating.model.DriverRatingModel;
import br.com.vanep.driverrating.repository.DriverRatingRepository;
import br.com.vanep.media.enums.MediaVisibility;
import br.com.vanep.media.enums.StorageProvider;
import br.com.vanep.media.model.MediaFileModel;
import br.com.vanep.media.repository.MediaFileRepository;
import br.com.vanep.proposal.dto.ProposalResponseDTO;
import br.com.vanep.proposal.enums.ProposalAdjustmentField;
import br.com.vanep.proposal.enums.ProposalStatus;
import br.com.vanep.proposal.model.ProposalAdjustmentModel;
import br.com.vanep.proposal.model.ProposalItemModel;
import br.com.vanep.proposal.model.ProposalModel;
import br.com.vanep.proposal.repository.ProposalAdjustmentRepository;
import br.com.vanep.proposal.repository.ProposalRepository;
import br.com.vanep.proposal.service.ProposalService;
import br.com.vanep.schedule.dto.ScheduleSlotRequestDTO;
import br.com.vanep.schedule.service.ScheduleService;
import br.com.vanep.school.model.SchoolModel;
import br.com.vanep.school.repository.SchoolRepository;
import br.com.vanep.school.service.SchoolService;
import br.com.vanep.servicerequest.dto.ServiceRequestDriverResponseDTO;
import br.com.vanep.servicerequest.enums.ServiceRequestStatus;
import br.com.vanep.servicerequest.model.ServiceRequestDayModel;
import br.com.vanep.servicerequest.model.ServiceRequestItemModel;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import br.com.vanep.servicerequest.repository.ServiceRequestRepository;
import br.com.vanep.servicerequest.service.ServiceRequestService;
import br.com.vanep.shared.document.enums.DocumentStatus;
import br.com.vanep.shared.enums.AdjustmentPolicy;
import br.com.vanep.shared.enums.CancellationPolicy;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.shared.enums.SchoolShift;
import br.com.vanep.state.model.StateModel;
import br.com.vanep.state.repository.StateRepository;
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
import java.util.Map;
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
  @Autowired private CountryRepository countries;
  @Autowired private StateRepository states;
  @Autowired private CityRepository cities;
  @Autowired private AddressRepository addresses;
  @Autowired private SchoolRepository schools;
  @Autowired private SchoolService schoolService;
  @Autowired private DependentRepository dependents;
  @Autowired private ServiceRequestRepository serviceRequests;
  @Autowired private ServiceRequestService serviceRequestService;
  @Autowired private ProposalRepository proposals;
  @Autowired private ProposalAdjustmentRepository adjustments;
  @Autowired private ProposalService proposalService;
  @Autowired private DriverRatingRepository ratings;
  @Autowired private PlatformTransactionManager transactionManager;

  private DriverModel driver;
  private ClientModel client;
  private ClientDriverModel link;
  private StateModel auditState;
  private TransactionTemplate readOnly;

  @BeforeEach
  void setUp() {
    readOnly = new TransactionTemplate(transactionManager);
    readOnly.setReadOnly(true);
    CountryModel country = new CountryModel();
    country.setName("Brasil");
    country.setIsoCode("BR");
    country.setPhoneCode("+55");
    country.setCurrency("BRL");
    country.setLocale("pt-BR");
    country = countries.save(country);
    StateModel state = new StateModel();
    state.setName("São Paulo");
    state.setUf("SP");
    state.setCountry(country);
    auditState = states.save(state);

    UserModel driverUser = saveUser("driver@vanep.com", UserType.DRIVER, "driver-user");
    driver = new DriverModel();
    driver.setUser(driverUser);
    driver.setDisplayName(driver.getUser().getName());
    driver.setWaitToleranceMinutes(5);
    driver = drivers.save(driver);

    UserModel clientUser = saveUser("client@vanep.com", UserType.CLIENT, "client-user");
    client = new ClientModel();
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
        () -> touchMeContractPage(findPendingContractsOfDriver("me-client"), 3),
        () -> {
          createMeContract(23);
          createMeContract(24);
          createMeContract(25);
        },
        reporter);

    recordHotspot(
        counter,
        hotspots,
        "ContractMeService.findPage (searched by student, whole response) — one client and two matching students per row",
        () -> createMeContract(26),
        () -> touchMeContractPage(findPendingContractsOfDriver("me-student"), 1),
        () -> {
          createMeContract(27);
          createMeContract(28);
          createMeContract(29);
        },
        reporter);

    List<Long> schoolIds = new ArrayList<>();
    recordHotspot(
        counter,
        hotspots,
        "SchoolService.findAddressesBySchoolIds — one address and city per school",
        () -> schoolIds.add(createSchoolWithOwnCity(0).getId()),
        () -> {
          Map<Long, AddressResponseDTO> found =
              schoolService.findAddressesBySchoolIds(List.copyOf(schoolIds));
          assertThat(found).hasSize(schoolIds.size());
          found.values().forEach(address -> assertThat(address.cityName()).isNotBlank());
        },
        () -> {
          schoolIds.add(createSchoolWithOwnCity(1).getId());
          schoolIds.add(createSchoolWithOwnCity(2).getId());
          schoolIds.add(createSchoolWithOwnCity(3).getId());
        },
        reporter);

    recordHotspot(
        counter,
        hotspots,
        "ServiceRequestService.findPageForDriver — one school, address and city per request",
        () -> createDriverRequestWithOwnSchoolCity(0),
        () ->
            touchDriverRequestPage(
                serviceRequestService.findPageForDriver(
                    driver.getUser().getToken(), null, null, PageRequest.of(0, 50))),
        () -> {
          createDriverRequestWithOwnSchoolCity(1);
          createDriverRequestWithOwnSchoolCity(2);
          createDriverRequestWithOwnSchoolCity(3);
        },
        reporter);

    VehicleModel answeredVan = createVehicleForDriver(driver, "ADJ1C33");
    recordHotspot(
        counter,
        hotspots,
        "ServiceRequestService.findPageForDriver — one proposal with a pending schedule adjustment per request",
        () -> createDriverRequestWithPendingAdjustment(answeredVan, 4),
        () -> touchPendingAdjustments(1),
        () -> {
          createDriverRequestWithPendingAdjustment(answeredVan, 5);
          createDriverRequestWithPendingAdjustment(answeredVan, 6);
          createDriverRequestWithPendingAdjustment(answeredVan, 7);
        },
        reporter);

    ClientDriverModel linkForContracts = createLinkForAudit("linkcontracts");
    recordHotspot(
        counter,
        hotspots,
        "ContractService.findByClientDriverToken — one school, address and city per contract",
        () -> createContractWithOwnSchoolCity(linkForContracts, 0),
        () ->
            touchLinkContracts(
                contractService.findByClientDriverToken(
                    linkForContracts.getToken(), ContractViewer.DRIVER)),
        () -> {
          createContractWithOwnSchoolCity(linkForContracts, 1);
          createContractWithOwnSchoolCity(linkForContracts, 2);
          createContractWithOwnSchoolCity(linkForContracts, 3);
        },
        reporter);

    ClientDriverModel proposalItemsLink = createLinkForAudit("proposalitems");
    VehicleModel proposalItemsVan =
        createVehicleForDriver(proposalItemsLink.getDriver(), "PRP1A11");
    ServiceRequestModel multiItemRequest = createRequestWithItems(proposalItemsLink, 1, 100);
    ProposalModel multiItemProposal =
        createProposalForRequest(multiItemRequest, proposalItemsVan, 1, ProposalStatus.DECLINED);
    recordHotspot(
        counter,
        hotspots,
        "ProposalService.findChainForClient — growing items with distinct schools, pickup addresses and cities",
        () -> {},
        () ->
            touchProposalChain(
                proposalService.findChainForClient(
                    proposalItemsLink.getClient().getUser().getToken(),
                    multiItemRequest.getToken()),
                true),
        () -> {
          addStudentToRequestAndProposal(multiItemRequest.getId(), multiItemProposal.getId(), 101);
          addStudentToRequestAndProposal(multiItemRequest.getId(), multiItemProposal.getId(), 102);
          addStudentToRequestAndProposal(multiItemRequest.getId(), multiItemProposal.getId(), 103);
        },
        reporter);

    ClientDriverModel proposalVersionsLink = createLinkForAudit("proposalversions");
    VehicleModel proposalVersionsVan =
        createVehicleForDriver(proposalVersionsLink.getDriver(), "PRV2B22");
    ServiceRequestModel versionedRequest = createRequestWithItems(proposalVersionsLink, 2, 200);
    recordHotspot(
        counter,
        hotspots,
        "ProposalService.findChainForClient & Driver — growing proposal versions on the same request",
        () ->
            createProposalForRequest(
                versionedRequest, proposalVersionsVan, 1, ProposalStatus.SUPERSEDED),
        () -> {
          touchProposalChain(
              proposalService.findChainForClient(
                  proposalVersionsLink.getClient().getUser().getToken(),
                  versionedRequest.getToken()),
              true);
          touchProposalChain(
              proposalService.findChainForDriver(
                  proposalVersionsLink.getDriver().getUser().getToken(),
                  versionedRequest.getToken()),
              false);
        },
        () -> {
          createProposalForRequest(
              versionedRequest, proposalVersionsVan, 2, ProposalStatus.SUPERSEDED);
          createProposalForRequest(
              versionedRequest, proposalVersionsVan, 3, ProposalStatus.SUPERSEDED);
          createProposalForRequest(
              versionedRequest, proposalVersionsVan, 4, ProposalStatus.DECLINED);
        },
        reporter);

    recordHotspot(
        counter,
        hotspots,
        "DriverRatingRepository.findNewestByDriverId (touch client.user, each rating by its own client)",
        () -> createRatingByNewClient(0),
        () ->
            touchRatings(
                ratings.findNewestByDriverId(driver.getId(), PageRequest.of(0, 10)).getContent()),
        () -> {
          createRatingByNewClient(1);
          createRatingByNewClient(2);
          createRatingByNewClient(3);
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

  private void createRatingByNewClient(int index) {
    ClientModel rater = new ClientModel();
    rater.setUser(saveUser("rater" + index + "@vanep.com", UserType.CLIENT, "Rater " + index));
    ClientDriverModel ratedLink = new ClientDriverModel();
    ratedLink.setClient(clients.save(rater));
    ratedLink.setDriver(driver);
    ratedLink.setOrigin(LinkOrigin.CLIENT_SEARCH);
    DriverRatingModel rating = new DriverRatingModel();
    rating.setLink(links.save(ratedLink));
    rating.setRating(new BigDecimal("4.00"));
    ratings.save(rating);
  }

  private static void touchRatings(List<DriverRatingModel> rows) {
    rows.forEach(row -> row.getLink().getClient().getUser().getName());
  }

  private void createDocumentForNewDriver(int index) {
    DriverModel owner = new DriverModel();
    owner.setUser(saveUser("owner" + index + "@vanep.com", UserType.DRIVER, "owner-" + index));
    owner.setDisplayName(owner.getUser().getName());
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
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(status -> saveContractDocumentForNewLink(index));
  }

  private void saveContractDocumentForNewLink(int index) {
    DriverModel rowDriver = new DriverModel();
    rowDriver.setUser(
        saveUser("docdriver" + index + "@vanep.com", UserType.DRIVER, "doc-driver-" + index));
    rowDriver.setDisplayName(rowDriver.getUser().getName());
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
    SchoolModel rowSchool = createSchoolWithOwnCity(300 + index);
    savedContract.addItem(createContractItem("Doc Aluno " + index, rowSchool.getId()));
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
    meContract.addItem(createItemOfNewStudent(rowClient, "me-student-a" + index));
    meContract.addItem(createItemOfNewStudent(rowClient, "me-student-b" + index));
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

  private ContractItemModel createItemOfNewStudent(ClientModel client, String name) {
    DependentModel student = new DependentModel();
    student.setClientId(client.getId());
    student.setName(name);
    ContractItemModel item = createContractItem(name);
    item.setDependentId(dependents.save(student).getId());
    return item;
  }

  private ContractItemModel createContractItem(String dependentName) {
    return createContractItem(dependentName, 1L);
  }

  private ContractItemModel createContractItem(String dependentName, Long schoolId) {
    ContractItemModel item = new ContractItemModel();
    item.setDependentId(1L);
    item.setSchoolId(schoolId);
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
    return contractService.findAll(
        filter, PageRequest.of(0, 2), ContractViewer.ADMIN_WITH_DIAGNOSTICS);
  }

  private Page<ContractListItemDTO> findPendingContractsOfDriver(String text) {
    return contractMeService.findPage(
        driver.getUser().getToken(), ContractMeGroup.PENDING, text, PageRequest.of(0, 50));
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
              assertThat(contract.items()).hasSize(1);
              assertThat(contract.items().getFirst().schoolAddress()).isNotNull();
            });
  }

  private CityModel createCity(String name) {
    CityModel city = new CityModel();
    city.setState(auditState);
    city.setName(name);
    return cities.save(city);
  }

  private AddressModel createAddressInCity(CityModel city, String street, String neighborhood) {
    AddressModel address = new AddressModel();
    address.setCity(city);
    address.setZipCode("13015904");
    address.setStreet(street);
    address.setNumber("10");
    address.setNeighborhood(neighborhood);
    return addresses.save(address);
  }

  private SchoolModel createSchoolWithOwnCity(int index) {
    CityModel city = createCity("Audit City " + index);
    AddressModel address = createAddressInCity(city, "Rua Escola " + index, "Centro " + index);
    SchoolModel school = new SchoolModel();
    school.setName("Escola " + index);
    school.setCity(city);
    school.setAddressId(address.getId());
    return schools.save(school);
  }

  private ClientDriverModel createLinkForAudit(String prefix) {
    DriverModel auditDriver = new DriverModel();
    auditDriver.setUser(
        saveUser(prefix + "-driver@vanep.com", UserType.DRIVER, prefix + "-driver"));
    auditDriver.setDisplayName(auditDriver.getUser().getName());
    auditDriver.setWaitToleranceMinutes(5);
    auditDriver = drivers.save(auditDriver);
    ClientModel auditClient = new ClientModel();
    auditClient.setUser(
        saveUser(prefix + "-client@vanep.com", UserType.CLIENT, prefix + "-client"));
    auditClient = clients.save(auditClient);
    ClientDriverModel auditLink = new ClientDriverModel();
    auditLink.setClient(auditClient);
    auditLink.setDriver(auditDriver);
    auditLink.setOrigin(LinkOrigin.CLIENT_SEARCH);
    return links.save(auditLink);
  }

  private VehicleModel createVehicleForDriver(DriverModel owner, String plate) {
    VehicleModel vehicle = new VehicleModel();
    vehicle.setDriver(owner);
    vehicle.setPlate(plate);
    vehicle.setBrand("Renault");
    vehicle.setModel("Master");
    vehicle.setManufactureYear(2022);
    vehicle.setColor("Branca");
    vehicle.setCapacity(15);
    return vehicles.save(vehicle);
  }

  private void createDriverRequestWithPendingAdjustment(VehicleModel van, int index) {
    ServiceRequestModel request = createDriverRequestWithOwnSchoolCity(index);
    request.setStatus(ServiceRequestStatus.ANSWERED);
    serviceRequests.save(request);
    ProposalModel proposal = createProposalForRequest(request, van, 1, ProposalStatus.SENT);
    ProposalAdjustmentModel adjustment = new ProposalAdjustmentModel();
    adjustment.setProposalId(proposal.getId());
    adjustment.setField(ProposalAdjustmentField.SCHEDULE);
    adjustment.setSuggestion(
        new ProposalAdjustmentModel.Suggestion.Schedule(
            List.of(
                new ProposalAdjustmentModel.Suggestion.Student(
                    proposal.getItems().iterator().next().getDependentId(),
                    List.of(
                        new ProposalAdjustmentModel.Suggestion.Slot(
                            DayOfWeek.MONDAY,
                            RouteLeg.OUTBOUND,
                            OperationShift.MORNING,
                            LocalTime.of(6, 40)))))));
    adjustments.save(adjustment);
  }

  private void touchPendingAdjustments(int minimumRows) {
    List<ServiceRequestDriverResponseDTO> answered =
        serviceRequestService
            .findPageForDriver(
                driver.getUser().getToken(),
                Set.of(ServiceRequestStatus.ANSWERED),
                null,
                PageRequest.of(0, 50))
            .getContent();
    assertThat(answered).hasSizeGreaterThanOrEqualTo(minimumRows);
    assertThat(answered)
        .allSatisfy(
            request ->
                assertThat(
                        request
                            .currentProposal()
                            .pendingAdjustments()
                            .getFirst()
                            .suggestion()
                            .students()
                            .getFirst()
                            .dependentToken())
                    .isEqualTo(request.items().getFirst().dependentToken()));
  }

  private ServiceRequestModel createDriverRequestWithOwnSchoolCity(int index) {
    ClientModel rowClient = new ClientModel();
    rowClient.setUser(
        saveUser("reqclient" + index + "@vanep.com", UserType.CLIENT, "req-client-" + index));
    rowClient = clients.save(rowClient);
    ClientDriverModel rowLink = new ClientDriverModel();
    rowLink.setClient(rowClient);
    rowLink.setDriver(driver);
    rowLink.setOrigin(LinkOrigin.CLIENT_SEARCH);
    rowLink = links.save(rowLink);
    return createRequestWithItems(rowLink, 1, 400 + index);
  }

  private ServiceRequestModel createRequestWithItems(
      ClientDriverModel targetLink, int itemCount, int seedBase) {
    ServiceRequestModel request = new ServiceRequestModel();
    request.setClientDriver(targetLink);
    request.setStatus(ServiceRequestStatus.DECLINED);
    request.setDesiredStartDate(LocalDate.now().plusMonths(1));
    request.setExpiresAt(Instant.now().plusSeconds(3600));
    for (int i = 0; i < itemCount; i++) {
      request.addItem(buildRequestItem(targetLink.getClient(), seedBase + i));
    }
    return serviceRequests.save(request);
  }

  private ServiceRequestItemModel buildRequestItem(ClientModel owner, int index) {
    SchoolModel school = createSchoolWithOwnCity(index);
    CityModel pickupCity = createCity("Pickup City " + index);
    AddressModel pickup = createAddressInCity(pickupCity, "Rua Casa " + index, "Bairro " + index);
    DependentModel dependent = new DependentModel();
    dependent.setClientId(owner.getId());
    dependent.setName("Aluno " + index);
    dependent.setBirthDate(LocalDate.of(2017, 5, 10));
    dependent.setSchoolId(school.getId());
    dependent.setAddressId(pickup.getId());
    dependent = dependents.save(dependent);

    ServiceRequestItemModel item = new ServiceRequestItemModel();
    item.setDependentId(dependent.getId());
    item.setSchoolId(school.getId());
    item.setPickupCityId(pickupCity.getId());
    item.setSnapshot(
        new ServiceRequestItemModel.Snapshot(
            ServiceRequestItemModel.Snapshot.CURRENT_VERSION,
            new ServiceRequestItemModel.Snapshot.Dependent(
                dependent.getName(), dependent.getBirthDate()),
            new ServiceRequestItemModel.Snapshot.School(school.getName()),
            new ServiceRequestItemModel.Snapshot.Pickup(
                pickupCity.getName(), "SP", pickup.getNeighborhood())));
    ServiceRequestDayModel day = new ServiceRequestDayModel();
    day.setWeekday(DayOfWeek.MONDAY);
    day.setSchoolShift(SchoolShift.MORNING);
    day.setNeedsOutbound(true);
    day.setNeedsReturn(true);
    item.addDay(day);
    return item;
  }

  private ProposalModel createProposalForRequest(
      ServiceRequestModel request, VehicleModel van, int version, ProposalStatus status) {
    return new TransactionTemplate(transactionManager)
        .execute(
            tx -> {
              ServiceRequestModel managed =
                  serviceRequests.findWithItemsByIdIn(List.of(request.getId())).getFirst();
              ProposalModel proposal = new ProposalModel();
              proposal.setClientDriver(managed.getClientDriver());
              proposal.setServiceRequest(managed);
              proposal.setVersion(version);
              proposal.setStatus(status);
              proposal.setValidUntil(Instant.now().plusSeconds(3600));
              proposal.setStartsOn(LocalDate.now().plusDays(10));
              proposal.setEndsOn(LocalDate.now().plusMonths(10));
              proposal.setTotalAmount(new BigDecimal("4200.00"));
              proposal.setInstallments(10);
              proposal.setDueDay(5);
              proposal.setAdjustmentPolicy(AdjustmentPolicy.NONE);
              proposal.setCancellationPolicy(CancellationPolicy.NOTICE_30_DAYS);
              proposal.setVehicleId(van.getId());
              proposal.setSnapshot(
                  new ProposalModel.Snapshot(
                      ProposalModel.Snapshot.CURRENT_VERSION,
                      new ProposalModel.Snapshot.Vehicle(
                          van.getPlate(),
                          van.getBrand(),
                          van.getModel(),
                          van.getManufactureYear(),
                          van.getColor(),
                          van.getCapacity())));
              for (ServiceRequestItemModel requestItem : managed.getItems()) {
                proposal.addItem(buildProposalItem(requestItem.getDependentId()));
              }
              return proposals.save(proposal);
            });
  }

  private void addStudentToRequestAndProposal(Long requestId, Long proposalId, int index) {
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(
            tx -> {
              ServiceRequestModel managedRequest =
                  serviceRequests.findWithItemsByIdIn(List.of(requestId)).getFirst();
              ServiceRequestItemModel addedItem =
                  buildRequestItem(managedRequest.getClientDriver().getClient(), index);
              managedRequest.addItem(addedItem);
              serviceRequests.saveAndFlush(managedRequest);

              ProposalModel managedProposal = proposals.findById(proposalId).orElseThrow();
              managedProposal.addItem(buildProposalItem(addedItem.getDependentId()));
              proposals.saveAndFlush(managedProposal);
            });
  }

  private ProposalItemModel buildProposalItem(Long dependentId) {
    ProposalItemModel item = new ProposalItemModel();
    item.setDependentId(dependentId);
    item.setSchedule(
        schedules.create(
            List.of(
                new ScheduleSlotRequestDTO(
                    DayOfWeek.MONDAY,
                    RouteLeg.OUTBOUND,
                    OperationShift.MORNING,
                    LocalTime.of(6, 40)))));
    return item;
  }

  private void createContractWithOwnSchoolCity(ClientDriverModel targetLink, int index) {
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(
            tx -> {
              SchoolModel rowSchool = createSchoolWithOwnCity(500 + index);
              LocalDate startsOn = LocalDate.now().plusDays(index);
              ContractModel rowContract = new ContractModel();
              rowContract.setClientDriver(targetLink);
              rowContract.setStatus(ContractStatus.ENDED);
              rowContract.setStartsOn(startsOn);
              rowContract.setEndsOn(startsOn.plusMonths(10));
              rowContract.setTotalAmount(new BigDecimal("4200.00"));
              rowContract.setInstallments(12);
              rowContract.setDueDay(5);
              VehicleModel rowVehicle =
                  createVehicleForDriver(targetLink.getDriver(), "LKC%dA11".formatted(index));
              rowVehicle.setPhotoFront(saveMedia());
              rowVehicle.setPhotoSide(saveMedia());
              rowContract.setVehicleId(vehicles.save(rowVehicle).getId());
              rowContract.addItem(createContractItem("Link Aluno " + index, rowSchool.getId()));
              contracts.save(rowContract);
            });
  }

  private static void touchDriverRequestPage(Page<ServiceRequestDriverResponseDTO> page) {
    assertThat(page.getContent()).isNotEmpty();
    assertThat(page.getContent())
        .allSatisfy(
            request -> {
              assertThat(request.items()).isNotEmpty();
              assertThat(request.items().getFirst().schoolAddress()).isNotNull();
            });
  }

  private static void touchLinkContracts(List<ContractResponseDTO> list) {
    assertThat(list).isNotEmpty();
    assertThat(list)
        .allSatisfy(
            contract -> {
              assertThat(contract.driverWaitToleranceMinutes()).isEqualTo(5);
              assertThat(contract.items()).hasSize(1);
              assertThat(contract.items().getFirst().schoolAddress()).isNotNull();
              assertThat(contract.items().getFirst().pickupStateUf()).isEqualTo("SP");
              assertThat(contract.vehicle()).isNotNull();
            });
  }

  private static void touchProposalChain(List<ProposalResponseDTO> chain, boolean clientView) {
    assertThat(chain).isNotEmpty();
    assertThat(chain)
        .allSatisfy(
            proposal -> {
              assertThat(proposal.driverWaitToleranceMinutes()).isEqualTo(5);
              assertThat(proposal.items()).isNotEmpty();
              proposal
                  .items()
                  .forEach(
                      item -> {
                        assertThat(item.schoolAddress()).isNotNull();
                        if (clientView) {
                          assertThat(item.pickupAddress()).isNotNull();
                          assertThat(item.dependentAge()).isNull();
                        } else {
                          assertThat(item.pickupAddress()).isNull();
                          assertThat(item.dependentAge()).isNotNull();
                        }
                      });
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
