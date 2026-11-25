package br.com.vanep.contract.service;

import br.com.vanep.address.model.AddressModel;
import br.com.vanep.address.repository.AddressRepository;
import br.com.vanep.city.model.CityModel;
import br.com.vanep.city.repository.CityRepository;
import br.com.vanep.clientdriver.enums.RelationshipStatus;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.clientdriver.service.LinkStatusPolicy;
import br.com.vanep.contract.dto.ContractCreateRequestDTO;
import br.com.vanep.contract.dto.ContractItemRequestDTO;
import br.com.vanep.contract.dto.ContractResponseDTO;
import br.com.vanep.contract.dto.ContractTokensDTO;
import br.com.vanep.contract.dto.ContractUpdateRequestDTO;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.enums.ContractTermsViolation;
import br.com.vanep.contract.event.ContractCreatedEvent;
import br.com.vanep.contract.mapper.ContractMapper;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractItemRepository;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.dto.ContractDocumentResponseDTO;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.service.ContractDocumentService;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.schedule.dto.ScheduleSlotRequestDTO;
import br.com.vanep.schedule.model.ScheduleSlotModel;
import br.com.vanep.schedule.service.ScheduleService;
import br.com.vanep.school.model.SchoolModel;
import br.com.vanep.school.repository.SchoolRepository;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.unlinkedpassenger.service.UnlinkedPassengerService;
import br.com.vanep.vehicle.repository.VehicleRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ContractService {

  private final ContractRepository contracts;
  private final ContractItemRepository items;
  private final ClientDriverRepository links;
  private final DependentRepository dependents;
  private final SchoolRepository schools;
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
  private final ApplicationEventPublisher events;
  private final MessageSource messages;

  public ContractService(
      ContractRepository contracts,
      ContractItemRepository items,
      ClientDriverRepository links,
      DependentRepository dependents,
      SchoolRepository schools,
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
      ApplicationEventPublisher events,
      MessageSource messages) {
    this.contracts = contracts;
    this.items = items;
    this.links = links;
    this.dependents = dependents;
    this.schools = schools;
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
    this.events = events;
    this.messages = messages;
  }

  @Transactional
  public ContractResponseDTO create(ContractCreateRequestDTO request) {
    // The lock makes a block of the same link wait for the contract, or the contract see it.
    ClientDriverModel link =
        links
            .lockByToken(request.clientDriverToken())
            .orElseThrow(() -> notFound("client_driver.not_found"));
    ensureLinkCanBeContracted(link);
    ensureValidTerms(
        request.startsOn(), request.endsOn(), request.totalAmount(), request.installments());
    ensureDistinctDependents(request.items());
    ensureNoActiveContract(link);

    ContractModel contract = new ContractModel();
    contract.setClientDriver(link);
    contract.setStatus(ContractStatus.ACTIVE);
    contract.setStartsOn(request.startsOn());
    contract.setEndsOn(request.endsOn());
    contract.setTotalAmount(request.totalAmount());
    contract.setInstallments(request.installments());
    contract.setDueDay(request.dueDay());
    request.items().forEach(itemRequest -> contract.addItem(createItem(link, itemRequest)));

    ContractModel saved = writeKeepingOneActiveContract(() -> contracts.save(contract));
    recomputeLinkStatus(link);
    retireMergedPassengers(saved, saved.getItems());
    events.publishEvent(new ContractCreatedEvent(saved.getToken(), link.getToken()));
    return toResponse(saved, saved.getItems());
  }

  @Transactional(readOnly = true)
  public ContractResponseDTO findByToken(String token) {
    return toResponse(requireContract(token));
  }

  @Transactional(readOnly = true)
  public List<ContractResponseDTO> findByClientDriverToken(String clientDriverToken) {
    ClientDriverModel link = requireLink(clientDriverToken);
    return toResponses(contracts.findByClientDriverId(link.getId()));
  }

  @Transactional(readOnly = true)
  public Page<ContractResponseDTO> findAll(Pageable pageable) {
    return findAll(null, pageable);
  }

  @Transactional(readOnly = true)
  public Page<ContractResponseDTO> findAll(
      ContractDocumentStatus documentStatus, Pageable pageable) {
    Page<ContractModel> page =
        documentStatus == null
            ? contracts.findPage(pageable)
            : contracts.findPageByDocumentStatus(documentStatus, pageable);
    Map<Long, List<ContractItemModel>> itemsByContract = findItemsByContract(page.getContent());
    ContractTokensDTO tokens = findTokens(page.getContent(), itemsByContract);
    Map<Long, ContractDocumentResponseDTO> documentsByContract = findDocuments(page.getContent());
    return page.map(contract -> toResponse(contract, itemsByContract, tokens, documentsByContract));
  }

  @Transactional
  public ContractResponseDTO update(String token, ContractUpdateRequestDTO request) {
    ContractModel contract = requireContract(token);
    if (request.status().isPresent()) {
      changeStatus(contract, request.status().get());
    }
    return toResponse(contract);
  }

  @Transactional
  public void delete(String token) {
    ContractModel contract = requireContract(token);
    contracts.delete(contract);
    recomputeLinkStatus(contract.getClientDriver());
  }

  @Transactional
  public ContractResponseDTO restore(String token) {
    if (!contracts.existsDeletedByToken(token)) {
      throw notFound("contract.not_found");
    }
    if (contracts.existsActiveConflictForRestore(token)) {
      throw conflict("contract.active_conflict");
    }
    writeKeepingOneActiveContract(() -> contracts.restoreByToken(token));
    items.restoreByContractToken(token);
    items.restoreSchedulesByContractToken(token);
    items.restoreSlotsByContractToken(token);

    ContractModel contract = requireContract(token);
    List<ContractItemModel> restoredItems = items.findByContractIdIn(List.of(contract.getId()));
    if (ContractStatus.SIGNED_AND_NOT_ENDED.contains(contract.getStatus())) {
      links.lockByToken(contract.getClientDriver().getToken());
      ensureSlotsFree(restoredItems);
    }
    recomputeLinkStatus(contract.getClientDriver());
    retireMergedPassengers(contract, restoredItems);
    return toResponse(contract, restoredItems);
  }

  void changeStatus(ContractModel contract, ContractStatus target) {
    if (target == null) {
      throw badRequest("contract.status.required");
    }
    if (target == ContractStatus.SUPERSEDED) {
      throw unprocessableEntity("contract.status.requires_successor");
    }
    if (!transitionPolicy.allows(contract.getStatus(), target)) {
      throw conflict("contract.status.invalid_transition");
    }
    if (target == ContractStatus.ACTIVE) {
      ensureNoActiveContract(contract.getClientDriver());
    }
    if (target == ContractStatus.SIGNED) {
      ensureDocumentReady(contract);
      links.lockByToken(contract.getClientDriver().getToken());
      ensureSlotsFree(items.findByContractIdIn(List.of(contract.getId())));
    }
    contract.setStatus(target);
    writeKeepingOneActiveContract(() -> contracts.saveAndFlush(contract));
    recomputeLinkStatus(contract.getClientDriver());
    if (target == ContractStatus.ACTIVE) {
      retireMergedPassengers(contract, items.findByContractIdIn(List.of(contract.getId())));
    }
  }

  void retireMergedPassengers(ContractModel contract, Collection<ContractItemModel> contractItems) {
    if (!inForce(contract)) {
      return;
    }
    unlinkedPassengers.retireMergedPassengers(
        contract.getClientDriver().getDriver().getId(),
        contractItems.stream().map(item -> item.getDependentId()).toList());
  }

  void ensureDocumentReady(ContractModel contract) {
    documents.ensureReadyForSigning(contract.getId());
  }

  // A signed contract reserves the slot, so two contracts of the same dependent can never both get
  // there by signing or restoring at once: the lock makes the second one see the first.
  void ensureSlotsFree(List<ContractItemModel> contractItems) {
    dependents.lockByIdIn(contractItems.stream().map(item -> item.getDependentId()).toList());
    contractItems.forEach(item -> ensureNoSlotConflict(item));
  }

  boolean inForce(ContractModel contract) {
    if (contract.getStatus() != ContractStatus.ACTIVE) {
      return false;
    }
    LocalDate today = LocalDate.now(TripService.SERVICE_ZONE);
    return !contract.getStartsOn().isAfter(today) && !contract.getEndsOn().isBefore(today);
  }

  <T> T writeKeepingOneActiveContract(Supplier<T> write) {
    try {
      return write.get();
    } catch (DataIntegrityViolationException concurrentActivation) {
      throw conflict("contract.active_conflict");
    }
  }

  ContractItemModel createItem(ClientDriverModel link, ContractItemRequestDTO request) {
    DependentModel dependent =
        dependents
            .lockByToken(request.dependentToken())
            .orElseThrow(() -> notFound("dependent.not_found"));
    ContractItemModel item = buildItem(link, dependent, request.slots());
    ensureNoSlotConflict(item);
    return item;
  }

  // The dependent must be locked by the caller: the item copies its school and address.
  ContractItemModel buildItem(
      ClientDriverModel link, DependentModel dependent, List<ScheduleSlotRequestDTO> slots) {
    if (!link.getClient().getId().equals(dependent.getClientId())) {
      throw unprocessableEntity("contract.item.dependent_not_in_link");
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
      throw unprocessableEntity("contract.item.school_required");
    }
    return schools
        .findById(dependent.getSchoolId())
        .orElseThrow(() -> unprocessableEntity("contract.item.school_required"));
  }

  AddressModel findAddressOf(DependentModel dependent) {
    if (dependent.getAddressId() == null) {
      throw unprocessableEntity("contract.item.address_required");
    }
    return addresses
        .findById(dependent.getAddressId())
        .orElseThrow(() -> unprocessableEntity("contract.item.address_required"));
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
      throw unprocessableEntity("contract.driver.not_approved");
    }
    if (link.getStatus() == RelationshipStatus.BLOCKED) {
      throw unprocessableEntity("contract.link.blocked");
    }
  }

  void ensureValidTerms(
      LocalDate startsOn, LocalDate endsOn, BigDecimal totalAmount, Integer installments) {
    termsPolicy
        .validate(startsOn, endsOn, totalAmount, installments)
        .ifPresent(
            violation -> {
              throw unprocessableEntity(messageKey(violation));
            });
  }

  String messageKey(ContractTermsViolation violation) {
    return switch (violation) {
      case PERIOD_INVALID -> "contract.period.invalid";
      case PERIOD_TOO_LONG -> "contract.period.too_long";
      case INSTALLMENT_BELOW_ONE_CENT -> "contract.installments.below_one_cent";
    };
  }

  void ensureDistinctDependents(List<ContractItemRequestDTO> itemRequests) {
    long distinctDependents =
        itemRequests.stream().map(itemRequest -> itemRequest.dependentToken()).distinct().count();
    if (distinctDependents < itemRequests.size()) {
      throw badRequest("contract.item.duplicate_dependent");
    }
  }

  void ensureNoActiveContract(ClientDriverModel link) {
    if (contracts.findActiveByClientDriverId(link.getId()).isPresent()) {
      throw conflict("contract.active_conflict");
    }
  }

  void ensureNoSlotConflict(ContractItemModel item) {
    if (collidesWithSignedContract(item)) {
      throw conflict("contract.item.slot_conflict");
    }
  }

  boolean collidesWithSignedContract(ContractItemModel item) {
    Long ownScheduleId = item.getSchedule().getId();
    List<ScheduleSlotModel> taken =
        items
            .findSlotsByDependentIdAndContractStatusIn(
                item.getDependentId(), ContractStatus.SIGNED_AND_NOT_ENDED)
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

  ContractResponseDTO toResponse(ContractModel contract) {
    return toResponse(contract, items.findByContractIdIn(List.of(contract.getId())));
  }

  ContractResponseDTO toResponse(
      ContractModel contract, Collection<ContractItemModel> contractItems) {
    return mapper.toResponse(
        contract,
        contractItems,
        findTokens(List.of(contract), List.copyOf(contractItems)),
        findDocuments(List.of(contract)).get(contract.getId()));
  }

  List<ContractResponseDTO> toResponses(List<ContractModel> contractList) {
    Map<Long, List<ContractItemModel>> itemsByContract = findItemsByContract(contractList);
    ContractTokensDTO tokens = findTokens(contractList, itemsByContract);
    Map<Long, ContractDocumentResponseDTO> documentsByContract = findDocuments(contractList);
    return contractList.stream()
        .map(contract -> toResponse(contract, itemsByContract, tokens, documentsByContract))
        .toList();
  }

  ContractResponseDTO toResponse(
      ContractModel contract,
      Map<Long, List<ContractItemModel>> itemsByContract,
      ContractTokensDTO tokens,
      Map<Long, ContractDocumentResponseDTO> documentsByContract) {
    return mapper.toResponse(
        contract,
        itemsByContract.getOrDefault(contract.getId(), List.of()),
        tokens,
        documentsByContract.get(contract.getId()));
  }

  Map<Long, ContractDocumentResponseDTO> findDocuments(List<ContractModel> contractList) {
    return documents.findResponsesByContractIdIn(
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
    return contracts.findByToken(token).orElseThrow(() -> notFound("contract.not_found"));
  }

  ClientDriverModel requireLink(String token) {
    return links.findByToken(token).orElseThrow(() -> notFound("client_driver.not_found"));
  }

  ResponseStatusException conflict(String key) {
    return new ResponseStatusException(HttpStatus.CONFLICT, message(key));
  }

  ResponseStatusException notFound(String key) {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, message(key));
  }

  ResponseStatusException badRequest(String key) {
    return new ResponseStatusException(HttpStatus.BAD_REQUEST, message(key));
  }

  ResponseStatusException unprocessableEntity(String key) {
    return new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, message(key));
  }

  String message(String key) {
    return messages.getMessage(key, null, LocaleContextHolder.getLocale());
  }
}
