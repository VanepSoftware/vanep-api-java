package br.com.vanep.schooltransportcredential.service;

import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.drivercnh.model.DriverCnhModel;
import br.com.vanep.drivercnh.repository.DriverCnhRepository;
import br.com.vanep.driverdocument.model.DriverDocumentModel;
import br.com.vanep.driverdocument.repository.DriverDocumentRepository;
import br.com.vanep.schooltransportcredential.dto.ContractCredentialsResponseDTO;
import br.com.vanep.schooltransportcredential.dto.CredentialStatusDTO;
import br.com.vanep.schooltransportcredential.dto.DriverVehicleDTO;
import br.com.vanep.schooltransportcredential.dto.SchoolTransportCredentialsDTO;
import br.com.vanep.schooltransportcredential.dto.SchoolTransportCredentialsResponseDTO;
import br.com.vanep.schooltransportcredential.enums.CredentialRequirement;
import br.com.vanep.schooltransportcredential.enums.CredentialState;
import br.com.vanep.schooltransportcredential.mapper.SchoolTransportCredentialMapper;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.vehicle.model.VehicleModel;
import br.com.vanep.vehicle.repository.VehicleRepository;
import br.com.vanep.vehicledocument.model.VehicleDocumentModel;
import br.com.vanep.vehicledocument.repository.VehicleDocumentRepository;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SchoolTransportCredentialService {

  private final DriverCnhRepository cnhs;
  private final DriverDocumentRepository driverDocuments;
  private final VehicleDocumentRepository vehicleDocuments;
  private final VehicleRepository vehicles;
  private final ContractRepository contracts;
  private final SchoolTransportCredentialPolicy policy;
  private final SchoolTransportCredentialMapper mapper;

  public SchoolTransportCredentialService(
      DriverCnhRepository cnhs,
      DriverDocumentRepository driverDocuments,
      VehicleDocumentRepository vehicleDocuments,
      VehicleRepository vehicles,
      ContractRepository contracts,
      SchoolTransportCredentialPolicy policy,
      SchoolTransportCredentialMapper mapper) {
    this.cnhs = cnhs;
    this.driverDocuments = driverDocuments;
    this.vehicleDocuments = vehicleDocuments;
    this.vehicles = vehicles;
    this.contracts = contracts;
    this.policy = policy;
    this.mapper = mapper;
  }

  @Transactional(readOnly = true)
  public SchoolTransportCredentialsDTO findCredentials(
      Long driverId, @Nullable Long vehicleId, LocalDate date) {
    DriverVehicleDTO pair = new DriverVehicleDTO(driverId, vehicleId);
    return Objects.requireNonNull(findCredentials(List.of(pair), date).get(pair));
  }

  // Three statements for the whole batch: a list answers every row with the same reads.
  @Transactional(readOnly = true)
  public Map<DriverVehicleDTO, SchoolTransportCredentialsDTO> findCredentials(
      Collection<DriverVehicleDTO> pairs, LocalDate date) {
    if (pairs.isEmpty()) {
      return Map.of();
    }
    Set<Long> driverIds = pairs.stream().map(pair -> pair.driverId()).collect(Collectors.toSet());
    Set<Long> vehicleIds = pairs.stream().map(pair -> pair.vehicleId()).collect(Collectors.toSet());
    Map<Long, List<DriverCnhModel>> cnhsByDriver =
        cnhs.findByDriverIdInAndSupersededAtIsNull(driverIds).stream()
            .collect(Collectors.groupingBy(cnh -> cnh.getDriver().getId()));
    Map<Long, List<DriverDocumentModel>> documentsByDriver =
        driverDocuments.findByDriverIdInAndSupersededAtIsNull(driverIds).stream()
            .collect(Collectors.groupingBy(document -> document.getDriver().getId()));
    Map<Long, List<VehicleDocumentModel>> documentsByVehicle =
        vehicleDocuments.findUnsupersededByVehicleIdIn(vehicleIds).stream()
            .collect(Collectors.groupingBy(document -> document.getVehicle().getId()));
    return pairs.stream()
        .distinct()
        .collect(
            Collectors.toMap(
                pair -> pair,
                pair ->
                    policy.evaluate(
                        cnhsByDriver.getOrDefault(pair.driverId(), List.of()),
                        documentsByDriver.getOrDefault(pair.driverId(), List.of()),
                        documentsOfActiveVanOf(
                            pair, documentsByVehicle.getOrDefault(pair.vehicleId(), List.of())),
                        date)));
  }

  // A van counts only while it is active and still the driver's.
  List<VehicleDocumentModel> documentsOfActiveVanOf(
      DriverVehicleDTO pair, List<VehicleDocumentModel> documents) {
    return documents.stream()
        .filter(document -> document.getVehicle().isActive())
        .filter(document -> document.getVehicle().getDriver().getId().equals(pair.driverId()))
        .toList();
  }

  @Transactional(readOnly = true)
  public SchoolTransportCredentialsResponseDTO findTodayForVehicle(String vehicleToken) {
    VehicleModel vehicle =
        vehicles
            .findByToken(vehicleToken)
            .orElseThrow(() -> ApiProblemException.notFound("vehicle.not_found"));
    if (!vehicle.isActive()) {
      throw ApiProblemException.unprocessable("vehicle.inactive");
    }
    LocalDate today = today();
    SchoolTransportCredentialsDTO credentials =
        findCredentials(vehicle.getDriver().getId(), vehicle.getId(), today);
    return mapper.toResponse(vehicle.getToken(), today, credentials);
  }

  @Transactional(readOnly = true)
  public ContractCredentialsResponseDTO findTodayForContract(String contractToken) {
    ContractModel contract =
        contracts
            .findByToken(contractToken)
            .orElseThrow(() -> ApiProblemException.notFound("contract.not_found"));
    DriverVehicleDTO pair =
        new DriverVehicleDTO(
            contract.getClientDriver().getDriver().getId(), contract.getVehicleId());
    Set<Long> driverIds = Set.of(pair.driverId());
    List<DriverCnhModel> driverCnhs = cnhs.findByDriverIdInAndSupersededAtIsNull(driverIds);
    List<DriverDocumentModel> documentsOfDriver =
        driverDocuments.findByDriverIdInAndSupersededAtIsNull(driverIds);
    List<VehicleDocumentModel> documentsOfVan =
        pair.vehicleId() == null
            ? List.of()
            : documentsOfActiveVanOf(
                pair, vehicleDocuments.findUnsupersededByVehicleIdIn(Set.of(pair.vehicleId())));
    LocalDate today = today();
    List<CredentialStatusDTO> statuses =
        Arrays.stream(CredentialRequirement.values())
            .map(
                requirement ->
                    policy.describe(
                        requirement,
                        policy.submissionsOf(
                            requirement, driverCnhs, documentsOfDriver, documentsOfVan),
                        today))
            .filter(status -> shownToGuardian(status))
            .toList();
    return mapper.toContractResponse(today, statuses);
  }

  // An optional credential the driver never proved is not missing, so it is left out.
  static boolean shownToGuardian(CredentialStatusDTO status) {
    return !status.requirement().isOptional() || status.state() == CredentialState.VALID;
  }

  public static LocalDate today() {
    return LocalDate.now(TripService.SERVICE_ZONE);
  }
}
