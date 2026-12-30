package br.com.vanep.contract.service;

import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.address.model.AddressModel;
import br.com.vanep.address.repository.AddressRepository;
import br.com.vanep.city.model.CityModel;
import br.com.vanep.city.repository.CityRepository;
import br.com.vanep.clientdriver.enums.RelationshipStatus;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.clientdriver.service.LinkStatusPolicy;
import br.com.vanep.competingnegotiation.handler.RetireCompetingNegotiationsJobHandler;
import br.com.vanep.contract.dto.ContractResponseDTO;
import br.com.vanep.contract.dto.ContractTokensDTO;
import br.com.vanep.contract.dto.ContractUpdateRequestDTO;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.enums.ContractTermsViolation;
import br.com.vanep.contract.enums.ContractViewer;
import br.com.vanep.contract.enums.SignatureOutcome;
import br.com.vanep.contract.mapper.ContractMapper;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractAdminFilter;
import br.com.vanep.contract.repository.ContractAdminQueryRepository;
import br.com.vanep.contract.repository.ContractItemRepository;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.service.ContractDocumentService;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.service.JobService;
import br.com.vanep.schedule.dto.ScheduleSlotRequestDTO;
import br.com.vanep.schedule.model.ScheduleSlotModel;
import br.com.vanep.schedule.service.ScheduleService;
import br.com.vanep.school.model.SchoolModel;
import br.com.vanep.school.repository.SchoolRepository;
import br.com.vanep.school.service.SchoolService;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.unlinkedpassenger.service.UnlinkedPassengerService;
import br.com.vanep.vehicle.model.VehicleModel;
import br.com.vanep.vehicle.repository.VehicleRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ContractService {

  static final String ACTIVITY_SORT_PROPERTY = "updatedAt";

  private final ContractRepository contracts;
  private final ContractItemRepository items;
  private final ClientDriverRepository links;
  private final DependentRepository dependents;
  private final SchoolRepository schools;
  private final SchoolService schoolService;
  private final CityRepository cities;
  private final VehicleRepository vehicles;
  private final AddressRepository addresses;
  private final ScheduleService schedules;
  private final ContractTermsPolicy termsPolicy;
  private final ContractTransitionPolicy transitionPolicy;
  private final LinkStatusPolicy linkStatusPolicy;
  private final ContractMapper mapper;
  private final UnlinkedPassengerService unlinkedPassengers;
  private final ContractDocumentService documents;
  private final ContractAdminQueryRepository adminQueries;
  private final JobService jobs;
  private final Clock clock;

  public ContractService(
      ContractRepository contracts,
      ContractItemRepository items,
      ClientDriverRepository links,
      DependentRepository dependents,
      SchoolRepository schools,
      SchoolService schoolService,
      CityRepository cities,
      VehicleRepository vehicles,
      AddressRepository addresses,
      ScheduleService schedules,
      ContractTermsPolicy termsPolicy,
      ContractTransitionPolicy transitionPolicy,
      LinkStatusPolicy linkStatusPolicy,
      ContractMapper mapper,
      UnlinkedPassengerService unlinkedPassengers,
      ContractDocumentService documents,
      ContractAdminQueryRepository adminQueries,
      JobService jobs,
      Clock clock) {
    this.contracts = contracts;
    this.items = items;
    this.links = links;
    this.dependents = dependents;
    this.schools = schools;
    this.schoolService = schoolService;
    this.cities = cities;
    this.vehicles = vehicles;
    this.addresses = addresses;
    this.schedules = schedules;
    this.termsPolicy = termsPolicy;
    this.transitionPolicy = transitionPolicy;
    this.linkStatusPolicy = linkStatusPolicy;
    this.mapper = mapper;
    this.unlinkedPassengers = unlinkedPassengers;
    this.documents = documents;
    this.adminQueries = adminQueries;
    this.jobs = jobs;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public ContractResponseDTO findByToken(String token, ContractViewer viewer) {
    ContractModel contract = requireContract(token);
    return toResponse(contract, items.findByContractIdIn(List.of(contract.getId())), viewer);
  }

  @Transactional(readOnly = true)
  public List<ContractResponseDTO> findByClientDriverToken(
      String clientDriverToken, ContractViewer viewer) {
    ClientDriverModel link = requireLink(clientDriverToken);
    return toResponses(contracts.findByClientDriverId(link.getId()), viewer);
  }

  @Transactional(readOnly = true)
  public Page<ContractResponseDTO> findAll(
      ContractAdminFilter filter, Pageable pageable, ContractViewer viewer) {
    Page<ContractModel> page =
        adminQueries.findPage(filter, findActivityDirection(pageable.getSort()), pageable);
    Map<Long, List<ContractItemModel>> itemsByContract = findItemsByContract(page.getContent());
    ContractTokensDTO tokens = findTokens(page.getContent(), itemsByContract);
    Map<Long, VehicleModel> vehiclesById = findVehicles(page.getContent());
    Map<Long, AddressResponseDTO> schoolAddresses = findSchoolAddresses(itemsByContract);
    Map<Long, ContractDocumentModel> documentsByContract = findDocuments(page.getContent());
    LocalDate today = today();
    return page.map(
        contract ->
            toResponse(
                contract,
                itemsByContract,
                tokens,
                vehiclesById,
                schoolAddresses,
                today,
                documentsByContract,
                viewer));
  }

  Sort.Direction findActivityDirection(Sort sort) {
    if (sort.isUnsorted()) {
      return Sort.Direction.DESC;
    }
    List<Sort.Order> orders = sort.toList();
    if (orders.size() != 1 || !ACTIVITY_SORT_PROPERTY.equals(orders.getFirst().getProperty())) {
      throw ApiProblemException.badRequest("contract.sort.invalid");
    }
    return orders.getFirst().getDirection();
  }

  @Transactional
  public ContractResponseDTO update(
      String token, ContractUpdateRequestDTO request, ContractViewer viewer) {
    if (request.status().isPresent()) {
      // Lock the link before loading the contract so concurrent term transitions or manual updates
      // finish first and Hibernate reads fresh post-lock contract state.
      contracts
          .findClientDriverTokenByToken(token)
          .ifPresent(linkToken -> links.lockByToken(linkToken));
    }
    ContractModel contract = requireContract(token);
    if (request.status().isPresent()) {
      changeStatus(contract, request.status().get());
    }
    return toResponse(contract, items.findByContractIdIn(List.of(contract.getId())), viewer);
  }

  @Transactional
  public void delete(String token) {
    ContractModel contract = requireContract(token);
    contracts.delete(contract);
    recomputeLinkStatus(contract.getClientDriver());
  }

  @Transactional
  public ContractResponseDTO restore(String token, ContractViewer viewer) {
    if (!contracts.existsDeletedByToken(token)) {
      throw ApiProblemException.notFound("contract.not_found");
    }
    if (contracts.existsActiveConflictForRestore(token)) {
      throw ApiProblemException.conflict("contract.active_conflict");
    }
    writeKeepingOneActiveContract(() -> contracts.restoreByToken(token));
    items.restoreByContractToken(token);
    items.restoreSchedulesByContractToken(token);
    items.restoreSlotsByContractToken(token);

    ContractModel contract = requireContract(token);
    List<ContractItemModel> restoredItems = items.findByContractIdIn(List.of(contract.getId()));
    if (ContractStatus.SIGNED_AND_NOT_ENDED.contains(contract.getStatus())) {
      links.lockByToken(contract.getClientDriver().getToken());
      ensureSlotsFree(contract, restoredItems);
    }
    recomputeLinkStatus(contract.getClientDriver());
    retireMergedPassengers(contract, restoredItems, today());
    if (contract.getStatus() == ContractStatus.SIGNED
        || contract.getStatus() == ContractStatus.ACTIVE) {
      enqueueCompetingRetirement(contract.getToken());
    }
    return toResponse(contract, restoredItems, viewer);
  }

  // No route calls it: only both signatures at the provider make a contract signed this way.
  @Transactional(propagation = Propagation.MANDATORY)
  public SignatureOutcome markSignedBySignature(ContractModel contract) {
    links.lockByToken(contract.getClientDriver().getToken());
    if (!lockAndCheckSlots(contract, items.findByContractIdIn(List.of(contract.getId())))) {
      return SignatureOutcome.SLOT_TAKEN;
    }
    changeStatus(contract, ContractStatus.SIGNED);
    return SignatureOutcome.SIGNED;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void cancelBySignature(ContractModel contract) {
    changeStatus(contract, ContractStatus.CANCELLED);
  }

  void changeStatus(ContractModel contract, ContractStatus target) {
    changeStatus(contract, target, today());
  }

  void changeStatus(ContractModel contract, ContractStatus target, LocalDate today) {
    if (target == null) {
      throw ApiProblemException.badRequest("contract.status.required");
    }
    if (target == ContractStatus.SUPERSEDED) {
      throw ApiProblemException.unprocessable("contract.status.requires_successor");
    }
    if (!transitionPolicy.allows(contract.getStatus(), target)) {
      throw ApiProblemException.conflict("contract.status.invalid_transition");
    }
    if (target == ContractStatus.ACTIVE && contract.getStartsOn().isAfter(today)) {
      throw ApiProblemException.unprocessable("contract.activation.before_start");
    }
    // Every transition ends by updating the link, so it is locked before the contract is written.
    links.lockByToken(contract.getClientDriver().getToken());
    if (target == ContractStatus.ACTIVE) {
      ensureNoActiveContract(contract.getClientDriver());
    }
    if (target == ContractStatus.SIGNED) {
      ensureDocumentReady(contract);
      ensureSlotsFree(contract, items.findByContractIdIn(List.of(contract.getId())));
    }
    contract.setStatus(target);
    contract.setClosedAt(ContractStatus.CLOSED.contains(target) ? clock.instant() : null);
    writeKeepingOneActiveContract(() -> contracts.saveAndFlush(contract));
    recomputeLinkStatus(contract.getClientDriver());
    if (target == ContractStatus.SIGNED) {
      enqueueCompetingRetirement(contract.getToken());
    }
    if (target == ContractStatus.ACTIVE) {
      retireMergedPassengers(contract, items.findByContractIdIn(List.of(contract.getId())), today);
    }
  }

  void enqueueCompetingRetirement(String contractToken) {
    jobs.enqueue(
        JobType.RETIRE_COMPETING_NEGOTIATIONS,
        new RetireCompetingNegotiationsJobHandler.Payload(contractToken));
  }

  void retireMergedPassengers(
      ContractModel contract, Collection<ContractItemModel> contractItems, LocalDate today) {
    if (!inForce(contract, today)) {
      return;
    }
    unlinkedPassengers.retireMergedPassengers(
        contract.getClientDriver().getDriver().getId(),
        contractItems.stream().map(item -> item.getDependentId()).toList());
  }

  void ensureDocumentReady(ContractModel contract) {
    documents.ensureReadyForSigning(contract.getId());
  }

  void ensureSlotsFree(ContractModel contract, List<ContractItemModel> contractItems) {
    if (!lockAndCheckSlots(contract, contractItems)) {
      throw ApiProblemException.conflict("contract.item.slot_conflict");
    }
  }

  // A signed contract reserves the slot, so two contracts of the same dependent can never both get
  // there by signing or restoring at once: the lock makes the second one see the first.
  boolean lockAndCheckSlots(ContractModel contract, List<ContractItemModel> contractItems) {
    dependents.lockByIdIn(contractItems.stream().map(item -> item.getDependentId()).toList());
    return contractItems.stream()
        .noneMatch(
            item -> collidesWithSignedContract(item, contract.getStartsOn(), contract.getEndsOn()));
  }

  boolean inForce(ContractModel contract, LocalDate today) {
    if (contract.getStatus() != ContractStatus.ACTIVE) {
      return false;
    }
    return !contract.getStartsOn().isAfter(today) && !contract.getEndsOn().isBefore(today);
  }

  LocalDate today() {
    return LocalDate.now(clock.withZone(TripService.SERVICE_ZONE));
  }

  <T> T writeKeepingOneActiveContract(Supplier<T> write) {
    try {
      return write.get();
    } catch (DataIntegrityViolationException concurrentActivation) {
      throw ApiProblemException.conflict("contract.active_conflict");
    }
  }

  // The dependent must be locked by the caller: the item copies its school and address.
  ContractItemModel buildItem(
      ClientDriverModel link, DependentModel dependent, List<ScheduleSlotRequestDTO> slots) {
    if (!link.getClient().getId().equals(dependent.getClientId())) {
      throw ApiProblemException.unprocessable("contract.item.dependent_not_in_link");
    }
    SchoolModel school = findSchoolOf(dependent);
    AddressModel address = findAddressOf(dependent);

    ContractItemModel item = new ContractItemModel();
    item.setDependentId(dependent.getId());
    item.setSchoolId(school.getId());
    copyPickupAddress(address, item);
    item.setSnapshot(snapshotOf(dependent, school, address.getCity()));
    item.setSchedule(schedules.create(slots));
    return item;
  }

  SchoolModel findSchoolOf(DependentModel dependent) {
    if (dependent.getSchoolId() == null) {
      throw ApiProblemException.unprocessable("contract.item.school_required");
    }
    return schools
        .findById(dependent.getSchoolId())
        .orElseThrow(() -> ApiProblemException.unprocessable("contract.item.school_required"));
  }

  AddressModel findAddressOf(DependentModel dependent) {
    if (dependent.getAddressId() == null) {
      throw ApiProblemException.unprocessable("contract.item.address_required");
    }
    return addresses
        .findById(dependent.getAddressId())
        .orElseThrow(() -> ApiProblemException.unprocessable("contract.item.address_required"));
  }

  ContractItemModel.Snapshot snapshotOf(
      DependentModel dependent, SchoolModel school, CityModel pickupCity) {
    return new ContractItemModel.Snapshot(
        ContractItemModel.Snapshot.CURRENT_VERSION,
        new ContractItemModel.Snapshot.Dependent(dependent.getName(), dependent.getBirthDate()),
        new ContractItemModel.Snapshot.School(school.getName()),
        new ContractItemModel.Snapshot.Pickup(pickupCity.getName(), pickupCity.getState().getUf()));
  }

  void copyPickupAddress(AddressModel address, ContractItemModel item) {
    item.setPickupCityId(address.getCity().getId());
    item.setPickupZipCode(address.getZipCode());
    item.setPickupStreet(address.getStreet());
    item.setPickupNumber(address.getNumber());
    item.setPickupComplement(address.getComplement());
    item.setPickupNeighborhood(address.getNeighborhood());
    item.setPickupGooglePlaceId(address.getGooglePlaceId());
  }

  void ensureLinkCanBeContracted(ClientDriverModel link) {
    if (link.getDriver().getApprovalStatus() != DriverApprovalStatus.APPROVED) {
      throw ApiProblemException.unprocessable("contract.driver.not_approved");
    }
    if (link.getStatus() == RelationshipStatus.BLOCKED) {
      throw ApiProblemException.unprocessable("contract.link.blocked");
    }
  }

  void ensureValidTerms(
      LocalDate startsOn, LocalDate endsOn, BigDecimal totalAmount, Integer installments) {
    termsPolicy
        .validate(startsOn, endsOn, totalAmount, installments)
        .ifPresent(
            violation -> {
              throw ApiProblemException.unprocessable(messageKey(violation));
            });
  }

  String messageKey(ContractTermsViolation violation) {
    return switch (violation) {
      case PERIOD_INVALID -> "contract.period.invalid";
      case PERIOD_TOO_LONG -> "contract.period.too_long";
      case INSTALLMENT_BELOW_ONE_CENT -> "contract.installments.below_one_cent";
    };
  }

  void ensureNoActiveContract(ClientDriverModel link) {
    if (contracts.findActiveByClientDriverId(link.getId()).isPresent()) {
      throw ApiProblemException.conflict("contract.active_conflict");
    }
  }

  boolean collidesWithSignedContract(ContractItemModel item, LocalDate from, LocalDate to) {
    Long ownScheduleId = item.getSchedule().getId();
    List<ScheduleSlotModel> taken =
        items
            .findSlotsByDependentIdAndContractStatusIn(
                item.getDependentId(), ContractStatus.SIGNED_AND_NOT_ENDED, from, to)
            .stream()
            .filter(slot -> !Objects.equals(slot.getSchedule().getId(), ownScheduleId))
            .toList();
    return item.getSchedule().getSlots().stream()
        .anyMatch(
            slot ->
                taken.stream()
                    .anyMatch(
                        takenSlot ->
                            takenSlot.getWeekday() == slot.getWeekday()
                                && takenSlot.getLeg() == slot.getLeg()));
  }

  void recomputeLinkStatus(ClientDriverModel link) {
    RelationshipStatus derived =
        linkStatusPolicy.deriveStatus(
            link.getStatus(), contracts.findStatusesByClientDriverId(link.getId()));
    links.updateStatusUnlessBlocked(link.getId(), derived.name());
  }

  ContractResponseDTO toResponse(
      ContractModel contract, Collection<ContractItemModel> contractItems, ContractViewer viewer) {
    List<ContractItemModel> itemList = List.copyOf(contractItems);
    return mapper.toResponse(
        contract,
        itemList,
        findTokens(List.of(contract), itemList),
        vehicleOf(contract, findVehicles(List.of(contract))),
        findSchoolAddresses(itemList),
        today(),
        findDocuments(List.of(contract)).get(contract.getId()),
        viewer);
  }

  List<ContractResponseDTO> toResponses(List<ContractModel> contractList, ContractViewer viewer) {
    Map<Long, List<ContractItemModel>> itemsByContract = findItemsByContract(contractList);
    ContractTokensDTO tokens = findTokens(contractList, itemsByContract);
    Map<Long, VehicleModel> vehiclesById = findVehicles(contractList);
    Map<Long, AddressResponseDTO> schoolAddresses = findSchoolAddresses(itemsByContract);
    Map<Long, ContractDocumentModel> documentsByContract = findDocuments(contractList);
    LocalDate today = today();
    return contractList.stream()
        .map(
            contract ->
                toResponse(
                    contract,
                    itemsByContract,
                    tokens,
                    vehiclesById,
                    schoolAddresses,
                    today,
                    documentsByContract,
                    viewer))
        .toList();
  }

  ContractResponseDTO toResponse(
      ContractModel contract,
      Map<Long, List<ContractItemModel>> itemsByContract,
      ContractTokensDTO tokens,
      Map<Long, VehicleModel> vehiclesById,
      Map<Long, AddressResponseDTO> schoolAddresses,
      LocalDate today,
      Map<Long, ContractDocumentModel> documentsByContract,
      ContractViewer viewer) {
    return mapper.toResponse(
        contract,
        itemsByContract.getOrDefault(contract.getId(), List.of()),
        tokens,
        vehicleOf(contract, vehiclesById),
        schoolAddresses,
        today,
        documentsByContract.get(contract.getId()),
        viewer);
  }

  Map<Long, AddressResponseDTO> findSchoolAddresses(
      Map<Long, List<ContractItemModel>> itemsByContract) {
    return findSchoolAddresses(
        itemsByContract.values().stream().flatMap(list -> list.stream()).toList());
  }

  Map<Long, AddressResponseDTO> findSchoolAddresses(Collection<ContractItemModel> contractItems) {
    return schoolService.findAddressesBySchoolIds(idsOf(contractItems, item -> item.getSchoolId()));
  }

  // A removed van is out of the map: only a closed contract can point at one.
  Map<Long, VehicleModel> findVehicles(Collection<ContractModel> contractList) {
    List<Long> vehicleIds = idsOf(contractList, contract -> contract.getVehicleId());
    if (vehicleIds.isEmpty()) {
      return Map.of();
    }
    return vehicles.findByIdIn(vehicleIds).stream()
        .collect(Collectors.toMap(vehicle -> vehicle.getId(), vehicle -> vehicle));
  }

  @Nullable VehicleModel vehicleOf(ContractModel contract, Map<Long, VehicleModel> vehiclesById) {
    return contract.getVehicleId() == null ? null : vehiclesById.get(contract.getVehicleId());
  }

  Map<Long, ContractDocumentModel> findDocuments(List<ContractModel> contractList) {
    return documents.findByContractIdIn(
        contractList.stream().map(contract -> contract.getId()).toList());
  }

  ContractTokensDTO findTokens(
      Collection<ContractModel> contractList, Map<Long, List<ContractItemModel>> itemsByContract) {
    return findTokens(
        contractList, itemsByContract.values().stream().flatMap(list -> list.stream()).toList());
  }

  // One query per kind of token, whatever the number of contracts (rule 17). The queries are
  // native so a removed dependent, school, city or van still resolves.
  ContractTokensDTO findTokens(
      Collection<ContractModel> contractList, List<ContractItemModel> contractItems) {
    return new ContractTokensDTO(
        tokensOf(
            idsOf(contractItems, item -> item.getDependentId()),
            ids ->
                indexTokens(
                    dependents.findTokensByIdIn(ids), row -> row.getId(), row -> row.getToken())),
        tokensOf(
            idsOf(contractItems, item -> item.getSchoolId()),
            ids ->
                indexTokens(
                    schools.findTokensByIdIn(ids), row -> row.getId(), row -> row.getToken())),
        tokensOf(
            idsOf(contractItems, item -> item.getPickupCityId()),
            ids ->
                indexTokens(
                    cities.findTokensByIdIn(ids), row -> row.getId(), row -> row.getToken())),
        tokensOf(
            idsOf(contractList, contract -> contract.getVehicleId()),
            ids ->
                indexTokens(
                    vehicles.findTokensByIdIn(ids), row -> row.getId(), row -> row.getToken())));
  }

  <T> List<Long> idsOf(Collection<T> rows, Function<T, Long> id) {
    return rows.stream().map(id).filter(value -> value != null).distinct().toList();
  }

  Map<Long, String> tokensOf(List<Long> ids, Function<List<Long>, Map<Long, String>> find) {
    return ids.isEmpty() ? Map.of() : find.apply(ids);
  }

  <T> Map<Long, String> indexTokens(List<T> rows, Function<T, Long> id, Function<T, String> token) {
    return rows.stream().collect(Collectors.toMap(id, token));
  }

  Map<Long, List<ContractItemModel>> findItemsByContract(List<ContractModel> contractList) {
    if (contractList.isEmpty()) {
      return Map.of();
    }
    List<Long> contractIds = contractList.stream().map(contract -> contract.getId()).toList();
    return items.findByContractIdIn(contractIds).stream()
        .collect(Collectors.groupingBy(item -> item.getContract().getId()));
  }

  ContractModel requireContract(String token) {
    return contracts
        .findByToken(token)
        .orElseThrow(() -> ApiProblemException.notFound("contract.not_found"));
  }

  ClientDriverModel requireLink(String token) {
    return links
        .findByToken(token)
        .orElseThrow(() -> ApiProblemException.notFound("client_driver.not_found"));
  }
}
