package br.com.vanep.contract.seed;

import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contract.dto.ContractUpdateRequestDTO;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.enums.ContractViewer;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contract.service.ContractService;
import br.com.vanep.contractdocument.handler.GenerateContractPdfJobHandler;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.model.DependentSchoolDayModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.dependent.repository.DependentSchoolDayRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.proposal.dto.ProposalAcceptRequestDTO;
import br.com.vanep.proposal.dto.ProposalCreateRequestDTO;
import br.com.vanep.proposal.seed.ProposalSeeder;
import br.com.vanep.proposal.service.ProposalService;
import br.com.vanep.schooltransportcredential.service.SchoolTransportCredentialService;
import br.com.vanep.servicerequest.dto.ServiceRequestCreateRequestDTO;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import br.com.vanep.servicerequest.repository.ServiceRequestRepository;
import br.com.vanep.servicerequest.seed.ServiceRequestSeeder;
import br.com.vanep.servicerequest.service.ServiceRequestService;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.vehicle.model.VehicleModel;
import br.com.vanep.vehicle.repository.VehicleRepository;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.openapitools.jackson.nullable.JsonNullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class ContractSeeder {

  private static final Logger log = LoggerFactory.getLogger(ContractSeeder.class);

  private final ContractService contractService;
  private final ContractRepository contracts;
  private final ClientDriverRepository links;
  private final DependentRepository dependents;
  private final DependentSchoolDayRepository schoolDays;
  private final VehicleRepository vehicles;
  private final SchoolTransportCredentialService credentials;
  private final ServiceRequestRepository requests;
  private final ServiceRequestService serviceRequestService;
  private final ServiceRequestSeeder requestSeeder;
  private final ProposalService proposalService;
  private final ProposalSeeder proposalSeeder;
  private final GenerateContractPdfJobHandler pdfGenerator;
  private final TransactionTemplate transactions;

  public ContractSeeder(
      ContractService contractService,
      ContractRepository contracts,
      ClientDriverRepository links,
      DependentRepository dependents,
      DependentSchoolDayRepository schoolDays,
      VehicleRepository vehicles,
      SchoolTransportCredentialService credentials,
      ServiceRequestRepository requests,
      ServiceRequestService serviceRequestService,
      ServiceRequestSeeder requestSeeder,
      ProposalService proposalService,
      ProposalSeeder proposalSeeder,
      GenerateContractPdfJobHandler pdfGenerator,
      TransactionTemplate transactions) {
    this.contractService = contractService;
    this.contracts = contracts;
    this.links = links;
    this.dependents = dependents;
    this.schoolDays = schoolDays;
    this.vehicles = vehicles;
    this.credentials = credentials;
    this.requests = requests;
    this.serviceRequestService = serviceRequestService;
    this.requestSeeder = requestSeeder;
    this.proposalService = proposalService;
    this.proposalSeeder = proposalSeeder;
    this.pdfGenerator = pdfGenerator;
    this.transactions = transactions;
  }

  public void seed() {
    Optional<SeedContext> prepared =
        Objects.requireNonNull(transactions.execute(status -> prepareSeedContext()));
    if (prepared.isEmpty()) {
      return;
    }
    SeedContext context = prepared.get();

    String requestToken =
        serviceRequestService.send(context.clientUid(), context.serviceRequest()).token();
    ProposalCreateRequestDTO proposalRequest =
        Objects.requireNonNull(
            transactions.execute(status -> buildProposalRequest(requestToken, context)));
    String proposalToken =
        proposalService.send(context.driverUid(), requestToken, proposalRequest).token();
    String contractToken =
        Objects.requireNonNull(
            proposalService
                .accept(
                    context.clientUid(), proposalToken, new ProposalAcceptRequestDTO(true), false)
                .contractToken());

    transactions.executeWithoutResult(
        status -> pdfGenerator.perform(new GenerateContractPdfJobHandler.Payload(contractToken)));
    contractService.update(
        contractToken,
        new ContractUpdateRequestDTO(JsonNullable.of(ContractStatus.SIGNED)),
        ContractViewer.ADMIN);
    contractService.update(
        contractToken,
        new ContractUpdateRequestDTO(JsonNullable.of(ContractStatus.ACTIVE)),
        ContractViewer.ADMIN);
    log.info("Seed: active contract generated and activated for link {}.", context.linkToken());
  }

  Optional<SeedContext> prepareSeedContext() {
    ClientDriverModel link = links.findPage(PageRequest.of(0, 1)).stream().findFirst().orElse(null);
    if (link == null || !contracts.findByClientDriverId(link.getId()).isEmpty()) {
      return Optional.empty();
    }
    UserModel clientUser = link.getClient().getUser();
    DriverModel driver = link.getDriver();
    UserModel driverUser = driver.getUser();
    DependentModel dependent =
        dependents.findByClientId(link.getClient().getId()).stream()
            .min(Comparator.comparing(candidate -> candidate.getId()))
            .orElse(null);
    if (dependent == null) {
      log.info("Seed: contract seed skipped; the seeded link's client has no dependent.");
      return Optional.empty();
    }
    if (dependent.getSchoolId() == null || dependent.getAddressId() == null) {
      log.info("Seed: contract seed skipped; the dependent has no school or address.");
      return Optional.empty();
    }
    List<DependentSchoolDayModel> grid = schoolDays.findByDependentId(dependent.getId());
    VehicleModel vehicle =
        vehicles.findActiveWithPhotosByDriverId(driver.getId()).stream().findFirst().orElse(null);
    if (grid.isEmpty() || vehicle == null) {
      log.info("Seed: contract seed skipped; missing school days or active vehicle.");
      return Optional.empty();
    }
    if (!credentials
        .findCredentials(driver.getId(), vehicle.getId(), SchoolTransportCredentialService.today())
        .satisfied()) {
      log.info("Seed: contract seed skipped; the driver's credentials are incomplete.");
      return Optional.empty();
    }
    if (clientUser.getAddressId() == null || driverUser.getAddressId() == null) {
      log.info("Seed: contract seed skipped; a party has no personal address.");
      return Optional.empty();
    }

    LocalDate today = LocalDate.now(TripService.SERVICE_ZONE);
    return Optional.of(
        new SeedContext(
            link.getToken(),
            link.getClient().getId(),
            clientUser.getToken(),
            driverUser.getToken(),
            vehicle.getId(),
            requestSeeder.createRequest(driver, dependent, grid, today)));
  }

  ProposalCreateRequestDTO buildProposalRequest(String requestToken, SeedContext context) {
    ServiceRequestModel request =
        requests
            .findByTokenAndClientId(requestToken, context.clientId())
            .flatMap(
                found -> requests.findWithItemsByIdIn(List.of(found.getId())).stream().findFirst())
            .orElseThrow();
    VehicleModel vehicle = vehicles.findById(context.vehicleId()).orElseThrow();
    return proposalSeeder.createProposal(request, vehicle);
  }

  record SeedContext(
      String linkToken,
      Long clientId,
      String clientUid,
      String driverUid,
      Long vehicleId,
      ServiceRequestCreateRequestDTO serviceRequest) {}
}
