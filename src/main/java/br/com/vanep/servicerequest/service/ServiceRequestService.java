package br.com.vanep.servicerequest.service;

import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.address.model.AddressModel;
import br.com.vanep.address.repository.AddressRepository;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.enums.RelationshipStatus;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.service.ClientDriverService;
import br.com.vanep.contract.dto.DependentSlotDTO;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.repository.ContractItemRepository;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractreadiness.service.ContractReadinessService;
import br.com.vanep.conversation.model.ConversationModel;
import br.com.vanep.conversation.service.ConversationService;
import br.com.vanep.deadlinereminder.enums.DeadlineKind;
import br.com.vanep.deadlinereminder.service.DeadlineReminderService;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.model.DependentSchoolDayModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.dependent.repository.DependentSchoolDayRepository;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.proposal.dto.PendingCredentialResponseDTO;
import br.com.vanep.proposal.dto.ProposalSummaryResponseDTO;
import br.com.vanep.proposal.enums.ProposalStatus;
import br.com.vanep.proposal.mapper.ProposalMapper;
import br.com.vanep.proposal.model.ProposalAdjustmentModel;
import br.com.vanep.proposal.repository.ProposalAdjustmentRepository;
import br.com.vanep.proposal.repository.ProposalRepository;
import br.com.vanep.school.model.SchoolModel;
import br.com.vanep.school.repository.SchoolRepository;
import br.com.vanep.school.service.SchoolService;
import br.com.vanep.schooltransportcredential.dto.DriverVehicleDTO;
import br.com.vanep.schooltransportcredential.dto.SchoolTransportCredentialsDTO;
import br.com.vanep.schooltransportcredential.service.SchoolTransportCredentialService;
import br.com.vanep.servicerequest.dto.ServiceRequestClientResponseDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestCreateRequestDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestDayRequestDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestDeclineRequestDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestDriverResponseDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestItemRequestDTO;
import br.com.vanep.servicerequest.dto.TakenSlotResponseDTO;
import br.com.vanep.servicerequest.enums.ServiceRequestItemsViolation;
import br.com.vanep.servicerequest.enums.ServiceRequestStatus;
import br.com.vanep.servicerequest.enums.ServiceRequestWithdrawalReason;
import br.com.vanep.servicerequest.event.ServiceRequestEvent;
import br.com.vanep.servicerequest.mapper.ServiceRequestMapper;
import br.com.vanep.servicerequest.model.ServiceRequestItemModel;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import br.com.vanep.servicerequest.repository.ServiceRequestRepository;
import br.com.vanep.shared.enums.SchoolShift;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.service.UserService;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

@Service
public class ServiceRequestService {

  private static final Logger log = LoggerFactory.getLogger(ServiceRequestService.class);

  public static final Duration ANSWER_WINDOW = Duration.ofHours(72);
  static final int OPEN_LIMIT_PER_CLIENT = 5;

  private static final Set<ServiceRequestStatus> WITH_CURRENT_PROPOSAL =
      Set.of(ServiceRequestStatus.ANSWERED, ServiceRequestStatus.CONVERTED);

  private final ServiceRequestRepository requests;
  private final ProposalRepository proposals;
  private final ProposalAdjustmentRepository adjustments;
  private final ClientDriverService linkService;
  private final ConversationService conversationService;
  private final ContractRepository contracts;
  private final ContractItemRepository contractItems;
  private final ContractReadinessService readiness;
  private final UserService users;
  private final ClientRepository clients;
  private final DriverRepository drivers;
  private final DependentRepository dependents;
  private final DependentSchoolDayRepository schoolDays;
  private final SchoolRepository schools;
  private final SchoolService schoolService;
  private final AddressRepository addresses;
  private final ServiceRequestItemsPolicy itemsPolicy;
  private final ServiceRequestSlotPolicy slotPolicy;
  private final ServiceRequestTransitionPolicy transitionPolicy;
  private final ServiceRequestMapper mapper;
  private final ProposalMapper proposalMapper;
  private final SchoolTransportCredentialService credentials;
  private final TransactionTemplate transactions;
  private final ApplicationEventPublisher events;
  private final DeadlineReminderService deadlineReminders;
  private final Clock clock;

  public ServiceRequestService(
      ServiceRequestRepository requests,
      ProposalRepository proposals,
      ProposalAdjustmentRepository adjustments,
      ClientDriverService linkService,
      ConversationService conversationService,
      ContractRepository contracts,
      ContractItemRepository contractItems,
      ContractReadinessService readiness,
      UserService users,
      ClientRepository clients,
      DriverRepository drivers,
      DependentRepository dependents,
      DependentSchoolDayRepository schoolDays,
      SchoolRepository schools,
      SchoolService schoolService,
      AddressRepository addresses,
      ServiceRequestItemsPolicy itemsPolicy,
      ServiceRequestSlotPolicy slotPolicy,
      ServiceRequestTransitionPolicy transitionPolicy,
      ServiceRequestMapper mapper,
      ProposalMapper proposalMapper,
      SchoolTransportCredentialService credentials,
      TransactionTemplate transactions,
      ApplicationEventPublisher events,
      DeadlineReminderService deadlineReminders,
      Clock clock) {
    this.requests = requests;
    this.proposals = proposals;
    this.adjustments = adjustments;
    this.linkService = linkService;
    this.conversationService = conversationService;
    this.contracts = contracts;
    this.contractItems = contractItems;
    this.readiness = readiness;
    this.users = users;
    this.clients = clients;
    this.drivers = drivers;
    this.dependents = dependents;
    this.schoolDays = schoolDays;
    this.schools = schools;
    this.schoolService = schoolService;
    this.addresses = addresses;
    this.itemsPolicy = itemsPolicy;
    this.slotPolicy = slotPolicy;
    this.transitionPolicy = transitionPolicy;
    this.mapper = mapper;
    this.proposalMapper = proposalMapper;
    this.credentials = credentials;
    this.transactions = transactions;
    this.events = events;
    this.deadlineReminders = deadlineReminders;
    this.clock = clock;
  }

  @Transactional
  public ServiceRequestClientResponseDTO send(
      String callerUid, ServiceRequestCreateRequestDTO request) {
    UserModel caller = users.requireByTokenAndType(callerUid, UserType.CLIENT);
    ensureValidItems(request.items());
    ClientModel client = requireClientOf(caller);
    DriverModel driver = requireDriverTakingRequests(request.driverToken());
    // Lock an existing link before locking dependents so we match the global client_driver ->
    // dependent lock order and avoid stale L1 reads against a concurrent block.
    Optional<ClientDriverModel> existingLink = linkService.lockByPair(client, driver);
    existingLink.ifPresent(existing -> ensureLinkTakesRequests(existing));
    List<DependentModel> chosen = lockOwnDependents(client, request.items());
    List<DependentSchoolDayModel> grids = schoolDays.findByDependentIdIn(idsOf(chosen));
    ensureReady(caller, chosen, grids);
    ServiceRequestModel draft = newRequest(request, chosen, grids);
    ensureSlotsFree(draft, chosen);

    ClientDriverModel link =
        existingLink.orElseGet(
            () -> {
              ClientDriverModel created =
                  keepingOneOpenRequestPerPair(
                      () -> linkService.findOrCreateForRequest(client, driver));
              ensureLinkTakesRequests(created);
              return created;
            });
    ensureNoOpenRequest(link);
    ensureBelowOpenLimit(client);
    draft.setClientDriver(link);
    ServiceRequestModel saved = keepingOneOpenRequestPerPair(() -> requests.saveAndFlush(draft));
    ConversationModel conversation = conversationService.findOrCreateForRequest(client, driver);
    deadlineReminders.schedule(
        DeadlineKind.SERVICE_REQUEST, saved.getToken(), saved.getExpiresAt());
    events.publishEvent(
        new ServiceRequestEvent.Sent(saved.getToken(), driver.getUser().getToken()));
    return mapper.toClientResponse(saved, tokensById(chosen), null, conversation.getToken());
  }

  @Transactional(readOnly = true)
  public ServiceRequestClientResponseDTO findForClient(String callerUid, String token) {
    ClientModel client = requireCallerClient(callerUid);
    return toClientResponse(requireOfClient(client, token));
  }

  @Transactional(readOnly = true)
  public Page<ServiceRequestClientResponseDTO> findPageForClient(
      String callerUid,
      Set<ServiceRequestStatus> statuses,
      @Nullable Boolean awaitingSignature,
      String conversationToken,
      Pageable pageable) {
    ClientModel client = requireCallerClient(callerUid);
    Set<ServiceRequestStatus> matching = statusesMatching(statuses);
    Page<ServiceRequestModel> page =
        conversationToken == null
            ? findPageOfClient(client.getId(), matching, awaitingSignature, pageable)
            : findPageOfConversation(
                conversationToken,
                pair -> pair.clientId().equals(client.getId()),
                matching,
                pageable);
    Map<Long, ServiceRequestModel> withItems = withItems(page.getContent());
    Map<Long, String> tokens = dependentTokensOf(withItems.values());
    Map<Long, ProposalSummaryResponseDTO> current = clientSummariesOf(withItems.values(), tokens);
    Map<Long, String> conversationTokens = conversationTokensOf(withItems.values());
    return page.map(
        request ->
            mapper.toClientResponse(
                Objects.requireNonNull(withItems.get(request.getId())),
                tokens,
                current.get(request.getId()),
                conversationTokens.get(request.getId())));
  }

  @Transactional(readOnly = true)
  public ServiceRequestDriverResponseDTO findForDriver(String callerUid, String token) {
    DriverModel driver = requireCallerDriver(callerUid);
    return toDriverResponse(requireOfDriver(driver, token));
  }

  @Transactional(readOnly = true)
  public Page<ServiceRequestDriverResponseDTO> findPageForDriver(
      String callerUid,
      Set<ServiceRequestStatus> statuses,
      String conversationToken,
      Pageable pageable) {
    DriverModel driver = requireCallerDriver(callerUid);
    Set<ServiceRequestStatus> matching = statusesMatching(statuses);
    Page<ServiceRequestModel> page =
        conversationToken == null
            ? requests.findPageByDriverIdAndStatusIn(driver.getId(), matching, pageable)
            : findPageOfConversation(
                conversationToken,
                pair -> pair.driverId().equals(driver.getId()),
                matching,
                pageable);
    Map<Long, ServiceRequestModel> withItems = withItems(page.getContent());
    Map<Long, String> tokens = dependentTokensOf(withItems.values());
    Map<Long, AddressResponseDTO> schoolAddresses = schoolAddressesOf(withItems.values());
    Map<Long, ProposalSummaryResponseDTO> current = driverSummariesOf(withItems.values(), tokens);
    Map<Long, String> conversationTokens = conversationTokensOf(withItems.values());
    LocalDate today = today();
    return page.map(
        request ->
            mapper.toDriverResponse(
                Objects.requireNonNull(withItems.get(request.getId())),
                tokens,
                schoolAddresses,
                today,
                current.get(request.getId()),
                conversationTokens.get(request.getId())));
  }

  @Transactional
  public void open(String callerUid, String token) {
    ServiceRequestModel request = requireOfDriver(requireCallerDriver(callerUid), token);
    requests.recordFirstOpening(request.getId(), clock.instant());
  }

  @Transactional
  public ServiceRequestClientResponseDTO withdraw(String callerUid, String token) {
    ClientModel client = requireCallerClient(callerUid);
    ServiceRequestModel request = requireOfClient(client, token);
    ServiceRequestStatus from = requireOpenFor(request, ServiceRequestStatus.WITHDRAWN);
    ensureChanged(
        requests.updateStatus(request.getId(), Set.of(from), ServiceRequestStatus.WITHDRAWN));
    closeSentProposalIfAnswered(from, request, ProposalStatus.DECLINED);
    events.publishEvent(
        new ServiceRequestEvent.Withdrawn(
            token, request.getClientDriver().getDriver().getUser().getToken()));
    return toClientResponse(requireOfClient(client, token));
  }

  @Transactional
  public ServiceRequestDriverResponseDTO decline(
      String callerUid, String token, ServiceRequestDeclineRequestDTO body) {
    DriverModel driver = requireCallerDriver(callerUid);
    ServiceRequestModel request = requireOfDriver(driver, token);
    ServiceRequestStatus from = requireOpenFor(request, ServiceRequestStatus.DECLINED);
    ensureChanged(
        requests.updateStatusWithDeclineReason(
            request.getId(),
            Set.of(from),
            ServiceRequestStatus.DECLINED,
            body.reason(),
            noteOf(body)));
    closeSentProposalIfAnswered(from, request, ProposalStatus.WITHDRAWN);
    events.publishEvent(
        new ServiceRequestEvent.Declined(
            token, request.getClientDriver().getClient().getUser().getToken()));
    return toDriverResponse(requireOfDriver(driver, token));
  }

  public void closeOpenRequestOf(
      ClientDriverModel link, ServiceRequestStatus closedAs, ProposalStatus proposalClosedAs) {
    requests
        .findByClientDriverIdAndStatusIn(link.getId(), ServiceRequestStatus.OPEN_STATUSES)
        .ifPresent(
            open -> {
              if (requests.updateStatus(open.getId(), ServiceRequestStatus.OPEN_STATUSES, closedAs)
                  > 0) {
                closeSentProposalOf(link.getId(), proposalClosedAs);
              }
            });
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public boolean withdrawForCompetingContract(
      Long requestId, String requestToken, Long clientDriverId, String driverUid) {
    int updated =
        requests.updateStatusWithWithdrawalReason(
            requestId,
            ServiceRequestStatus.OPEN_STATUSES,
            ServiceRequestStatus.WITHDRAWN,
            ServiceRequestWithdrawalReason.CONTRACTED_ELSEWHERE);
    if (updated == 0) {
      return false;
    }
    closeSentProposalOf(clientDriverId, ProposalStatus.DECLINED);
    events.publishEvent(
        new ServiceRequestEvent.RetiredForCompetingContract(requestToken, driverUid));
    return true;
  }

  public int expireOverdue(Instant now, int limit) {
    int expired = 0;
    for (Long id : requests.findOverdueOpenIds(now, Limit.of(limit))) {
      if (expire(id, now)) {
        expired++;
      }
    }
    return expired;
  }

  // A failing row is logged and retried next round, so it never holds back the rows behind it.
  boolean expire(Long id, Instant now) {
    try {
      return transactions.execute(status -> requests.expire(id, now)) > 0;
    } catch (RuntimeException unexpected) {
      log.warn("Service request {} failed to expire; retried next round.", id, unexpected);
      return false;
    }
  }

  void ensureValidItems(List<ServiceRequestItemRequestDTO> items) {
    itemsPolicy
        .validate(items)
        .ifPresent(
            violation -> {
              throw ApiProblemException.badRequest(messageKey(violation));
            });
  }

  String messageKey(ServiceRequestItemsViolation violation) {
    return switch (violation) {
      case DEPENDENT_DUPLICATE -> "service_request.item.dependent_duplicate";
      case WEEKDAY_DUPLICATE -> "service_request.day.weekday_duplicate";
      case DAY_WITHOUT_LEG -> "service_request.day.leg_required";
    };
  }

  DriverModel requireDriverTakingRequests(String driverToken) {
    DriverModel driver =
        drivers
            .findSearchableByToken(driverToken)
            .orElseThrow(() -> ApiProblemException.notFound("service_request.driver.not_found"));
    if (!driver.isAvailable()) {
      throw ApiProblemException.unprocessable("service_request.driver.not_available");
    }
    return driver;
  }

  List<DependentModel> lockOwnDependents(
      ClientModel client, List<ServiceRequestItemRequestDTO> items) {
    List<String> tokens = items.stream().map(item -> item.dependentToken()).toList();
    List<DependentModel> locked = dependents.lockByTokenInAndClientId(tokens, client.getId());
    if (locked.size() < tokens.size()) {
      throw ApiProblemException.notFound("service_request.dependent.not_found");
    }
    return locked;
  }

  void ensureReady(
      UserModel caller, List<DependentModel> chosen, List<DependentSchoolDayModel> grids) {
    if (!readiness.isReady(caller, chosen, grids)) {
      throw ApiProblemException.unprocessable("service_request.not_ready");
    }
  }

  void ensureSlotsFree(ServiceRequestModel draft, List<DependentModel> chosen) {
    if (chosen.isEmpty()) {
      return;
    }
    List<DependentSlotDTO> contracted =
        contractItems
            .findContractedSlotsOfDependents(
                idsOf(chosen), ContractStatus.SIGNED_AND_NOT_ENDED, draft.getDesiredStartDate())
            .stream()
            .map(slot -> slot.slot())
            .toList();
    List<TakenSlotResponseDTO> taken =
        slotPolicy.findTakenSlots(draft, contracted, tokensById(chosen));
    if (!taken.isEmpty()) {
      throw ApiProblemException.unprocessable("service_request.item.slot_taken")
          .withProperty("takenSlots", taken);
    }
  }

  ServiceRequestModel newRequest(
      ServiceRequestCreateRequestDTO body,
      List<DependentModel> chosen,
      List<DependentSchoolDayModel> grids) {
    Map<String, DependentModel> byToken = indexBy(chosen, dependent -> dependent.getToken());
    Map<Long, SchoolModel> schoolsById =
        indexBy(
            schools.findAllById(chosen.stream().map(dependent -> dependent.getSchoolId()).toList()),
            school -> school.getId());
    Map<Long, AddressModel> addressesById =
        indexBy(
            addresses.findAllById(
                chosen.stream().map(dependent -> dependent.getAddressId()).toList()),
            address -> address.getId());
    Map<Long, Map<DayOfWeek, SchoolShift>> gridsByDependent =
        grids.stream()
            .collect(
                Collectors.groupingBy(
                    day -> day.getDependentId(),
                    Collectors.toMap(day -> day.getWeekday(), day -> day.getSchoolShift())));

    ServiceRequestModel draft = new ServiceRequestModel();
    draft.setStatus(ServiceRequestStatus.OPEN);
    draft.setDesiredStartDate(body.desiredStartDate());
    draft.setNotes(StringUtils.hasText(body.notes()) ? body.notes().strip() : null);
    draft.setExpiresAt(clock.instant().plus(ANSWER_WINDOW));
    for (ServiceRequestItemRequestDTO itemRequest : body.items()) {
      DependentModel dependent = Objects.requireNonNull(byToken.get(itemRequest.dependentToken()));
      draft.addItem(
          newItem(
              itemRequest,
              dependent,
              schoolsById.get(dependent.getSchoolId()),
              addressesById.get(dependent.getAddressId()),
              gridsByDependent.getOrDefault(dependent.getId(), Map.of())));
    }
    return draft;
  }

  ServiceRequestItemModel newItem(
      ServiceRequestItemRequestDTO itemRequest,
      DependentModel dependent,
      @Nullable SchoolModel school,
      @Nullable AddressModel pickup,
      Map<DayOfWeek, SchoolShift> grid) {
    if (school == null || pickup == null) {
      throw ApiProblemException.unprocessable("service_request.not_ready");
    }
    ServiceRequestItemModel item = mapper.toItemModel(dependent, school, pickup);
    for (ServiceRequestDayRequestDTO day : itemRequest.days()) {
      SchoolShift schoolShift = grid.get(day.weekday());
      if (schoolShift == null) {
        throw ApiProblemException.unprocessable("service_request.day.no_school");
      }
      item.addDay(mapper.toDayModel(day, schoolShift));
    }
    return item;
  }

  void ensureLinkTakesRequests(ClientDriverModel link) {
    if (link.getStatus() == RelationshipStatus.BLOCKED) {
      throw ApiProblemException.unprocessable("service_request.link.blocked");
    }
    boolean hasContract =
        contracts.findStatusesByClientDriverId(link.getId()).stream()
            .anyMatch(status -> ContractStatus.IN_PROGRESS.contains(status));
    if (hasContract) {
      throw ApiProblemException.unprocessable("service_request.link.has_contract");
    }
  }

  void ensureNoOpenRequest(ClientDriverModel link) {
    if (requests
        .findByClientDriverIdAndStatusIn(link.getId(), ServiceRequestStatus.OPEN_STATUSES)
        .isPresent()) {
      throw ApiProblemException.conflict("service_request.open_exists");
    }
  }

  void ensureBelowOpenLimit(ClientModel client) {
    long open =
        requests.countByClientIdAndStatusIn(client.getId(), ServiceRequestStatus.OPEN_STATUSES);
    if (open >= OPEN_LIMIT_PER_CLIENT) {
      throw ApiProblemException.unprocessable("service_request.open_limit");
    }
  }

  // The pair's open-request index (and, for a first request, the pair's link index) decides the
  // race that the checks above cannot see.
  <T> T keepingOneOpenRequestPerPair(Supplier<T> write) {
    try {
      return write.get();
    } catch (DataIntegrityViolationException concurrentRequest) {
      throw ApiProblemException.conflict("service_request.open_exists");
    }
  }

  // An OPEN request past its deadline is already expired for the parties, even before the sweep.
  ServiceRequestStatus requireOpenFor(ServiceRequestModel request, ServiceRequestStatus target) {
    boolean overdue =
        request.getStatus() == ServiceRequestStatus.OPEN
            && !request.getExpiresAt().isAfter(clock.instant());
    if (!transitionPolicy.allows(request.getStatus(), target) || overdue) {
      throw ApiProblemException.conflict("service_request.not_open");
    }
    return request.getStatus();
  }

  void ensureChanged(int changedRows) {
    if (changedRows == 0) {
      throw ApiProblemException.conflict("service_request.not_open");
    }
  }

  void closeSentProposalIfAnswered(
      ServiceRequestStatus from, ServiceRequestModel request, ProposalStatus closedAs) {
    if (from == ServiceRequestStatus.ANSWERED) {
      closeSentProposalOf(request.getClientDriver().getId(), closedAs);
    }
  }

  void closeSentProposalOf(Long clientDriverId, ProposalStatus closedAs) {
    proposals
        .findByClientDriverIdAndStatus(clientDriverId, ProposalStatus.SENT)
        .ifPresent(
            proposal -> proposals.updateStatus(proposal.getId(), ProposalStatus.SENT, closedAs));
  }

  @Nullable String noteOf(ServiceRequestDeclineRequestDTO body) {
    String note = body.note();
    return StringUtils.hasText(note) ? note.strip() : null;
  }

  Set<ServiceRequestStatus> statusesMatching(Set<ServiceRequestStatus> statuses) {
    return statuses == null || statuses.isEmpty()
        ? EnumSet.allOf(ServiceRequestStatus.class)
        : Set.copyOf(statuses);
  }

  Page<ServiceRequestModel> findPageOfClient(
      Long clientId,
      Set<ServiceRequestStatus> statuses,
      @Nullable Boolean awaitingSignature,
      Pageable pageable) {
    return awaitingSignature == null
        ? requests.findPageByClientIdAndStatusIn(clientId, statuses, pageable)
        : requests.findPageByClientIdAndStatusInAndAwaitingSignature(
            clientId, statuses, awaitingSignature, pageable);
  }

  Page<ServiceRequestModel> findPageOfConversation(
      String conversationToken,
      Predicate<ConversationService.Pair> ofCaller,
      Set<ServiceRequestStatus> statuses,
      Pageable pageable) {
    return conversationService
        .findPairByToken(conversationToken)
        .filter(ofCaller)
        .map(
            pair ->
                requests.findPageByPairAndStatusIn(
                    pair.clientId(), pair.driverId(), statuses, pageable))
        .orElseGet(() -> Page.empty(pageable));
  }

  Map<Long, ServiceRequestModel> withItems(List<ServiceRequestModel> page) {
    if (page.isEmpty()) {
      return Map.of();
    }
    return indexBy(
        requests.findWithItemsByIdIn(page.stream().map(request -> request.getId()).toList()),
        request -> request.getId());
  }

  Map<Long, String> dependentTokensOf(Collection<ServiceRequestModel> loaded) {
    List<Long> dependentIds =
        loaded.stream()
            .flatMap(request -> request.getItems().stream())
            .map(item -> item.getDependentId())
            .distinct()
            .toList();
    if (dependentIds.isEmpty()) {
      return Map.of();
    }
    return dependents.findTokensByIdIn(dependentIds).stream()
        .collect(Collectors.toMap(row -> row.getId(), row -> row.getToken()));
  }

  Map<Long, String> tokensById(List<DependentModel> chosen) {
    return chosen.stream()
        .collect(
            Collectors.toMap(dependent -> dependent.getId(), dependent -> dependent.getToken()));
  }

  List<Long> idsOf(List<DependentModel> chosen) {
    return chosen.stream().map(dependent -> dependent.getId()).toList();
  }

  <K, V> Map<K, V> indexBy(Collection<V> values, Function<V, K> key) {
    return values.stream().collect(Collectors.toMap(key, value -> value));
  }

  ServiceRequestClientResponseDTO toClientResponse(ServiceRequestModel request) {
    Map<Long, String> tokens = dependentTokensOf(List.of(request));
    return mapper.toClientResponse(
        request,
        tokens,
        clientSummariesOf(List.of(request), tokens).get(request.getId()),
        conversationTokensOf(List.of(request)).get(request.getId()));
  }

  ServiceRequestDriverResponseDTO toDriverResponse(ServiceRequestModel request) {
    Map<Long, String> tokens = dependentTokensOf(List.of(request));
    return mapper.toDriverResponse(
        request,
        tokens,
        schoolAddressesOf(List.of(request)),
        today(),
        driverSummariesOf(List.of(request), tokens).get(request.getId()),
        conversationTokensOf(List.of(request)).get(request.getId()));
  }

  Map<Long, AddressResponseDTO> schoolAddressesOf(Collection<ServiceRequestModel> loaded) {
    List<Long> schoolIds =
        loaded.stream()
            .flatMap(request -> request.getItems().stream())
            .map(item -> item.getSchoolId())
            .filter(Objects::nonNull)
            .distinct()
            .toList();
    return schoolService.findAddressesBySchoolIds(schoolIds);
  }

  Map<Long, String> conversationTokensOf(Collection<ServiceRequestModel> loaded) {
    if (loaded.isEmpty()) {
      return Map.of();
    }
    Map<ConversationService.Pair, String> byPair =
        conversationService.findTokensOfPairs(
            loaded.stream().map(request -> pairOf(request)).collect(Collectors.toSet()));
    return loaded.stream()
        .filter(request -> byPair.containsKey(pairOf(request)))
        .collect(
            Collectors.toMap(request -> request.getId(), request -> byPair.get(pairOf(request))));
  }

  ConversationService.Pair pairOf(ServiceRequestModel request) {
    ClientDriverModel link = request.getClientDriver();
    return new ConversationService.Pair(link.getClient().getId(), link.getDriver().getId());
  }

  Map<Long, ProposalSummaryResponseDTO> clientSummariesOf(
      Collection<ServiceRequestModel> loaded, Map<Long, String> dependentTokens) {
    return summariesOf(
        loaded,
        (row, credentials, adjustments) ->
            proposalMapper.toClientSummaryResponse(row, credentials, adjustments, dependentTokens));
  }

  Map<Long, ProposalSummaryResponseDTO> driverSummariesOf(
      Collection<ServiceRequestModel> loaded, Map<Long, String> dependentTokens) {
    return summariesOf(
        loaded,
        (row, credentials, adjustments) ->
            proposalMapper.toDriverSummaryResponse(row, credentials, adjustments, dependentTokens));
  }

  interface SummaryFactory {
    ProposalSummaryResponseDTO create(
        ProposalRepository.CurrentProposalRow row,
        List<PendingCredentialResponseDTO> pendingCredentials,
        List<ProposalAdjustmentModel> pendingAdjustments);
  }

  // The credentials of every open proposal in the list are read together, once per driver and van,
  // and so are the adjustments.
  Map<Long, ProposalSummaryResponseDTO> summariesOf(
      Collection<ServiceRequestModel> loaded, SummaryFactory summaries) {
    List<Long> ids =
        loaded.stream()
            .filter(request -> WITH_CURRENT_PROPOSAL.contains(request.getStatus()))
            .map(request -> request.getId())
            .toList();
    if (ids.isEmpty()) {
      return Map.of();
    }
    List<ProposalRepository.CurrentProposalRow> rows =
        proposals.findCurrentByServiceRequestIdIn(ids);
    List<ProposalRepository.CurrentProposalRow> sent =
        rows.stream().filter(row -> row.getStatus() == ProposalStatus.SENT).toList();
    Map<DriverVehicleDTO, SchoolTransportCredentialsDTO> found =
        credentials.findCredentials(
            sent.stream().map(row -> pairOf(row)).collect(Collectors.toSet()),
            SchoolTransportCredentialService.today());
    Map<Long, List<ProposalAdjustmentModel>> pendingAdjustments = pendingAdjustmentsOf(sent);
    return rows.stream()
        .collect(
            Collectors.toMap(
                row -> row.getServiceRequestId(),
                row ->
                    summaries.create(
                        row,
                        row.getStatus() == ProposalStatus.SENT
                            ? proposalMapper.toPendingCredentials(
                                Objects.requireNonNull(found.get(pairOf(row))))
                            : List.of(),
                        pendingAdjustments.getOrDefault(row.getId(), List.of()))));
  }

  Map<Long, List<ProposalAdjustmentModel>> pendingAdjustmentsOf(
      List<ProposalRepository.CurrentProposalRow> sent) {
    if (sent.isEmpty()) {
      return Map.of();
    }
    return adjustments
        .findByProposalIdInAndAnsweredAtIsNullOrderByCreatedAtAscIdAsc(
            sent.stream().map(row -> row.getId()).toList())
        .stream()
        .collect(Collectors.groupingBy(adjustment -> adjustment.getProposalId()));
  }

  DriverVehicleDTO pairOf(ProposalRepository.CurrentProposalRow row) {
    return new DriverVehicleDTO(row.getDriverId(), row.getVehicleId());
  }

  LocalDate today() {
    return LocalDate.now(TripService.SERVICE_ZONE);
  }

  ClientModel requireCallerClient(String callerUid) {
    return requireClientOf(users.requireByTokenAndType(callerUid, UserType.CLIENT));
  }

  ClientModel requireClientOf(UserModel caller) {
    return clients
        .findByUserId(caller.getId())
        .orElseThrow(() -> ApiProblemException.notFound("client.profile.not_found"));
  }

  DriverModel requireCallerDriver(String callerUid) {
    UserModel caller = users.requireByTokenAndType(callerUid, UserType.DRIVER);
    return drivers
        .findByUserId(caller.getId())
        .orElseThrow(() -> ApiProblemException.notFound("user.driver_profile.not_found"));
  }

  ServiceRequestModel requireOfClient(ClientModel client, String token) {
    return requests
        .findByTokenAndClientId(token, client.getId())
        .orElseThrow(() -> ApiProblemException.notFound("service_request.not_found"));
  }

  ServiceRequestModel requireOfDriver(DriverModel driver, String token) {
    return requests
        .findByTokenAndDriverId(token, driver.getId())
        .orElseThrow(() -> ApiProblemException.notFound("service_request.not_found"));
  }
}
