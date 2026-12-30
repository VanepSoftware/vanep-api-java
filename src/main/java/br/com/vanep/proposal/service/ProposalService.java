package br.com.vanep.proposal.service;

import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.address.model.AddressModel;
import br.com.vanep.address.repository.AddressRepository;
import br.com.vanep.address.service.AddressService;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contract.dto.ContractGenerationRequestDTO;
import br.com.vanep.contract.enums.ContractTermsViolation;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contract.service.ContractGenerationService;
import br.com.vanep.contract.service.ContractTermsPolicy;
import br.com.vanep.deadlinereminder.enums.DeadlineKind;
import br.com.vanep.deadlinereminder.service.DeadlineReminderService;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.dependent.repository.DependentSchoolDayRepository;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.proposal.dto.PendingCredentialResponseDTO;
import br.com.vanep.proposal.dto.ProposalAcceptRequestDTO;
import br.com.vanep.proposal.dto.ProposalAdjustmentRequestDTO;
import br.com.vanep.proposal.dto.ProposalCreateRequestDTO;
import br.com.vanep.proposal.dto.ProposalDeclineRequestDTO;
import br.com.vanep.proposal.dto.ProposalItemRequestDTO;
import br.com.vanep.proposal.dto.ProposalResponseDTO;
import br.com.vanep.proposal.enums.ProposalAdjustmentViolation;
import br.com.vanep.proposal.enums.ProposalStatus;
import br.com.vanep.proposal.event.ProposalEvent;
import br.com.vanep.proposal.mapper.ProposalMapper;
import br.com.vanep.proposal.model.ProposalAdjustmentModel;
import br.com.vanep.proposal.model.ProposalModel;
import br.com.vanep.proposal.repository.ProposalAdjustmentRepository;
import br.com.vanep.proposal.repository.ProposalRepository;
import br.com.vanep.schedule.dto.ScheduleSlotRequestDTO;
import br.com.vanep.schedule.model.ScheduleModel;
import br.com.vanep.schedule.service.ScheduleService;
import br.com.vanep.school.service.SchoolService;
import br.com.vanep.schooltransportcredential.dto.SchoolTransportCredentialsDTO;
import br.com.vanep.schooltransportcredential.enums.CredentialRequirement;
import br.com.vanep.schooltransportcredential.service.SchoolTransportCredentialService;
import br.com.vanep.servicerequest.enums.ServiceRequestStatus;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import br.com.vanep.servicerequest.repository.ServiceRequestRepository;
import br.com.vanep.servicerequest.service.ServiceRequestService;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.service.UserService;
import br.com.vanep.vehicle.model.VehicleModel;
import br.com.vanep.vehicle.repository.VehicleRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

@Service
public class ProposalService {

  private static final Logger log = LoggerFactory.getLogger(ProposalService.class);

  static final int DEFAULT_VALID_DAYS = 7;

  private static final Duration KEEP_MIN_ANSWER_WINDOW = Duration.ofHours(24);
  private final ProposalRepository proposals;
  private final ProposalAdjustmentRepository adjustments;
  private final ServiceRequestRepository requests;
  private final UserService users;
  private final ClientRepository clients;
  private final DriverRepository drivers;
  private final DependentRepository dependents;
  private final DependentSchoolDayRepository schoolDays;
  private final AddressRepository addresses;
  private final AddressService addressService;
  private final SchoolService schoolService;
  private final VehicleRepository vehicles;
  private final SchoolTransportCredentialService credentials;
  private final ContractGenerationService contractGeneration;
  private final ContractRepository contracts;
  private final ClientDriverRepository links;
  private final ScheduleService schedules;
  private final ContractTermsPolicy termsPolicy;
  private final ProposalAcceptancePolicy acceptancePolicy;
  private final ProposalSlotsPolicy slotsPolicy;
  private final ProposalAdjustmentPolicy adjustmentPolicy;
  private final ProposalMapper mapper;
  private final TransactionTemplate transactions;
  private final ApplicationEventPublisher events;
  private final DeadlineReminderService deadlineReminders;
  private final Clock clock;

  public ProposalService(
      ProposalRepository proposals,
      ProposalAdjustmentRepository adjustments,
      ServiceRequestRepository requests,
      UserService users,
      ClientRepository clients,
      DriverRepository drivers,
      DependentRepository dependents,
      DependentSchoolDayRepository schoolDays,
      AddressRepository addresses,
      AddressService addressService,
      SchoolService schoolService,
      VehicleRepository vehicles,
      SchoolTransportCredentialService credentials,
      ContractGenerationService contractGeneration,
      ContractRepository contracts,
      ClientDriverRepository links,
      ScheduleService schedules,
      ContractTermsPolicy termsPolicy,
      ProposalAcceptancePolicy acceptancePolicy,
      ProposalSlotsPolicy slotsPolicy,
      ProposalAdjustmentPolicy adjustmentPolicy,
      ProposalMapper mapper,
      TransactionTemplate transactions,
      ApplicationEventPublisher events,
      DeadlineReminderService deadlineReminders,
      Clock clock) {
    this.proposals = proposals;
    this.adjustments = adjustments;
    this.requests = requests;
    this.users = users;
    this.clients = clients;
    this.drivers = drivers;
    this.dependents = dependents;
    this.schoolDays = schoolDays;
    this.addresses = addresses;
    this.addressService = addressService;
    this.schoolService = schoolService;
    this.vehicles = vehicles;
    this.credentials = credentials;
    this.contractGeneration = contractGeneration;
    this.contracts = contracts;
    this.links = links;
    this.schedules = schedules;
    this.termsPolicy = termsPolicy;
    this.acceptancePolicy = acceptancePolicy;
    this.slotsPolicy = slotsPolicy;
    this.adjustmentPolicy = adjustmentPolicy;
    this.mapper = mapper;
    this.transactions = transactions;
    this.events = events;
    this.deadlineReminders = deadlineReminders;
    this.clock = clock;
  }

  @Transactional
  public ProposalResponseDTO send(
      String callerUid, String requestToken, ProposalCreateRequestDTO body) {
    Instant now = clock.instant();
    DriverModel driver = requireCallerDriver(callerUid);
    ServiceRequestModel request = requireRequestOfDriver(driver, requestToken);
    ensureRequestTakesProposals(request, now);
    ensureValidTerms(body.startsOn(), body.endsOn(), body.totalAmount(), body.installments());
    Map<String, Long> requestedIds = requireItemsCoveringTheRequest(request, body.items());
    ensureOnlyRequestedLegs(request, requestedIds, body.items());
    VehicleModel vehicle = requireOwnActiveVehicle(driver, body.vehicleToken());
    ensureSchoolTransportCredentials(driver, vehicle);
    ensureDriverAddress(driver);
    // Read before the request row is locked, so a version sent meanwhile makes the writes miss.
    Optional<ProposalModel> current =
        proposals.findByClientDriverIdAndStatus(
            request.getClientDriver().getId(), ProposalStatus.SENT);
    Optional<ProposalModel> latest =
        proposals.findTopByServiceRequestIdOrderByVersionDesc(request.getId());

    ensureChanged(requests.answer(request.getId(), now), "proposal.request.not_open");
    current.ifPresent(
        sent ->
            ensureChanged(
                proposals.updateStatus(
                    sent.getId(), ProposalStatus.SENT, ProposalStatus.SUPERSEDED),
                "proposal.sent_conflict"));
    ProposalModel draft = newProposal(body, request, vehicle, latest, requestedIds, now);
    ProposalModel saved = keepingOneSentPerPair(() -> proposals.saveAndFlush(draft));
    deadlineReminders.schedule(DeadlineKind.PROPOSAL, saved.getToken(), saved.getValidUntil());
    events.publishEvent(
        new ProposalEvent.Sent(
            saved.getToken(), request.getClientDriver().getClient().getUser().getToken()));
    return toDriverResponse(requireOfDriver(driver, saved.getToken()));
  }

  @Transactional(readOnly = true)
  public ProposalResponseDTO findForClient(String callerUid, String token) {
    return toClientResponse(requireOfClient(requireCallerClient(callerUid), token));
  }

  @Transactional(readOnly = true)
  public ProposalResponseDTO findForDriver(String callerUid, String token) {
    return toDriverResponse(requireOfDriver(requireCallerDriver(callerUid), token));
  }

  @Transactional(readOnly = true)
  public List<ProposalResponseDTO> findChainForClient(String callerUid, String requestToken) {
    ClientModel client = requireCallerClient(callerUid);
    ServiceRequestModel request =
        requests
            .findByTokenAndClientId(requestToken, client.getId())
            .orElseThrow(() -> ApiProblemException.notFound("service_request.not_found"));
    List<ProposalModel> chain = proposals.findChainByServiceRequestId(request.getId());
    if (chain.isEmpty()) {
      return List.of();
    }
    Related related = relatedTo(request, chain);
    Map<Long, AddressResponseDTO> pickupAddresses = pickupAddressesOf(request);
    return chain.stream()
        .map(
            proposal ->
                mapper.toClientResponse(
                    proposal,
                    request,
                    related.dependentTokens(),
                    related.schoolAddresses(),
                    pickupAddresses,
                    related.adjustmentsOf(proposal),
                    related.contractTokenOf(proposal),
                    pendingCredentialsOf(proposal)))
        .toList();
  }

  @Transactional(readOnly = true)
  public List<ProposalResponseDTO> findChainForDriver(String callerUid, String requestToken) {
    ServiceRequestModel request =
        requireRequestOfDriver(requireCallerDriver(callerUid), requestToken);
    List<ProposalModel> chain = proposals.findChainByServiceRequestId(request.getId());
    if (chain.isEmpty()) {
      return List.of();
    }
    Related related = relatedTo(request, chain);
    Map<Long, String> vehicleTokens = vehicleTokensOf(chain);
    LocalDate today = today();
    return chain.stream()
        .map(
            proposal ->
                mapper.toDriverResponse(
                    proposal,
                    request,
                    related.dependentTokens(),
                    related.schoolAddresses(),
                    today,
                    related.adjustmentsOf(proposal),
                    vehicleTokens.get(proposal.getVehicleId()),
                    related.contractTokenOf(proposal),
                    pendingCredentialsOf(proposal)))
        .toList();
  }

  @Transactional
  public ProposalResponseDTO accept(
      String callerUid, String token, ProposalAcceptRequestDTO consent, boolean digitalSignature) {
    Instant now = clock.instant();
    ClientModel client = requireCallerClient(callerUid);
    ProposalModel proposal = requireOfClient(client, token);
    ensureChildDataConsent(consent);
    ensureCurrent(proposal);
    ensureNotExpired(proposal, now);
    ensureClientAddress(client);
    SchoolTransportCredentialsDTO credentials =
        ensureStillHolds(proposal, requireRequestWithItems(proposal));
    ContractGenerationRequestDTO generation =
        generationRequestOf(proposal, credentials, now, digitalSignature);

    ensureChanged(
        requests.updateStatus(
            proposal.getServiceRequest().getId(),
            Set.of(ServiceRequestStatus.ANSWERED),
            ServiceRequestStatus.CONVERTED),
        "proposal.not_current");
    ensureChanged(proposals.accept(proposal.getId(), now), "proposal.not_current");
    ContractModel contract = contractGeneration.generate(generation);
    ensureChanged(
        proposals.recordResultingContract(proposal.getId(), contract.getId()),
        "proposal.not_current");
    events.publishEvent(
        new ProposalEvent.Accepted(token, driverUidOf(proposal), contract.getToken()));
    return toClientResponse(requireOfClient(client, token));
  }

  @Transactional
  public ProposalResponseDTO decline(
      String callerUid, String token, ProposalDeclineRequestDTO body) {
    ClientModel client = requireCallerClient(callerUid);
    ProposalModel proposal = requireOfClient(client, token);
    ensureCurrent(proposal);

    ensureChanged(
        requests.updateStatus(
            proposal.getServiceRequest().getId(),
            Set.of(ServiceRequestStatus.ANSWERED),
            ServiceRequestStatus.WITHDRAWN),
        "proposal.not_current");
    ensureChanged(
        proposals.decline(proposal.getId(), body.reason(), noteOf(body)), "proposal.not_current");
    events.publishEvent(new ProposalEvent.Declined(token, driverUidOf(proposal)));
    return toClientResponse(requireOfClient(client, token));
  }

  @Transactional
  public ProposalResponseDTO requestAdjustment(
      String callerUid, String token, ProposalAdjustmentRequestDTO body) {
    ClientModel client = requireCallerClient(callerUid);
    ProposalModel proposal = requireOfClient(client, token);
    ensureCurrent(proposal);
    ensureNotExpired(proposal, clock.instant());
    ServiceRequestModel request = requireRequestWithItems(proposal);
    Map<String, Long> requestedIds = dependentIdsByToken(request);
    ensureValidAdjustment(body, request, requestedIds);
    ProposalAdjustmentModel adjustment =
        mapper.toAdjustmentModel(proposal.getId(), body, requestedIds);
    ensureAcceptableTerms(proposal, adjustment.getSuggestion());

    ensureChanged(proposals.touchSent(proposal.getId()), "proposal.not_current");
    adjustments.save(adjustment);
    events.publishEvent(
        new ProposalEvent.AdjustmentRequested(token, driverUidOf(proposal), body.field()));
    return toClientResponse(requireOfClient(client, token));
  }

  // Answers the pending adjustments without a new version; the family gets at least 24h to decide.
  @Transactional
  public ProposalResponseDTO keepCurrent(String callerUid, String token) {
    DriverModel driver = requireCallerDriver(callerUid);
    ProposalModel proposal = requireOfDriver(driver, token);
    ensureCurrent(proposal);
    Instant now = clock.instant();
    ensureNotExpired(proposal, now);

    ensureChanged(proposals.touchSent(proposal.getId()), "proposal.not_current");
    ensureChanged(
        adjustments.answerPending(proposal.getId(), now), "proposal.adjustment.none_pending");
    proposals.extendValidUntil(proposal.getId(), now.plus(KEEP_MIN_ANSWER_WINDOW));
    events.publishEvent(
        new ProposalEvent.KeptCurrent(
            token, proposal.getClientDriver().getClient().getUser().getToken()));
    return toDriverResponse(requireOfDriver(driver, token));
  }

  @Transactional
  public ProposalResponseDTO withdraw(String callerUid, String token) {
    DriverModel driver = requireCallerDriver(callerUid);
    ProposalModel proposal = requireOfDriver(driver, token);
    ensureCurrent(proposal);
    closeAndReopenRequest(proposal, ProposalStatus.WITHDRAWN, clock.instant());
    events.publishEvent(
        new ProposalEvent.Withdrawn(
            token, proposal.getClientDriver().getClient().getUser().getToken()));
    return toDriverResponse(requireOfDriver(driver, token));
  }

  public int expireOverdue(Instant now, int limit) {
    int expired = 0;
    for (Long id : proposals.findOverdueSentIds(now, Limit.of(limit))) {
      if (expire(id, now)) {
        expired++;
      }
    }
    return expired;
  }

  // A failing row is logged and retried next round, so it never holds back the rows behind it.
  boolean expire(Long id, Instant now) {
    try {
      transactions.executeWithoutResult(
          status ->
              closeAndReopenRequest(
                  proposals.findById(id).orElseThrow(), ProposalStatus.EXPIRED, now));
      return true;
    } catch (ApiProblemException changedMeanwhile) {
      log.debug("Proposal {} changed before it expired; skipped.", id);
      return false;
    } catch (RuntimeException unexpected) {
      log.warn("Proposal {} failed to expire; retried next round.", id, unexpected);
      return false;
    }
  }

  void closeAndReopenRequest(ProposalModel proposal, ProposalStatus closedAs, Instant now) {
    Instant reopenedExpiresAt = now.plus(ServiceRequestService.ANSWER_WINDOW);
    ServiceRequestModel request = proposal.getServiceRequest();
    // Read before reopen, which clears the persistence context and detaches a lazy request.
    String requestToken = request.getToken();
    ensureChanged(requests.reopen(request.getId(), reopenedExpiresAt), "proposal.not_current");
    ensureChanged(
        proposals.updateStatus(proposal.getId(), ProposalStatus.SENT, closedAs),
        "proposal.not_current");
    deadlineReminders.schedule(DeadlineKind.SERVICE_REQUEST, requestToken, reopenedExpiresAt);
  }

  // The contract qualifies the driver by their personal address, which the onboarding leaves
  // optional.
  void ensureDriverAddress(DriverModel driver) {
    if (driver.getUser().getAddressId() == null) {
      throw ApiProblemException.unprocessable("proposal.driver_address_required");
    }
  }

  // A document awaiting Vanep's review does not hold the proposal back; the accept waits for it.
  void ensureSchoolTransportCredentials(DriverModel driver, VehicleModel vehicle) {
    Set<CredentialRequirement> awaitingDriver =
        credentialsOf(driver.getId(), vehicle.getId()).awaitingDriver();
    if (!awaitingDriver.isEmpty()) {
      throw ApiProblemException.unprocessable("proposal.credentials.invalid")
          .withProperty(
              "failedCredentials",
              awaitingDriver.stream().sorted().map(requirement -> requirement.name()).toList());
    }
  }

  SchoolTransportCredentialsDTO credentialsOf(Long driverId, @Nullable Long vehicleId) {
    return credentials.findCredentials(
        driverId, vehicleId, SchoolTransportCredentialService.today());
  }

  void ensureRequestTakesProposals(ServiceRequestModel request, Instant now) {
    boolean open = ServiceRequestStatus.OPEN_STATUSES.contains(request.getStatus());
    boolean overdue =
        request.getStatus() == ServiceRequestStatus.OPEN && !request.getExpiresAt().isAfter(now);
    if (!open || overdue) {
      throw ApiProblemException.conflict("proposal.request.not_open");
    }
  }

  void ensureValidAdjustment(
      ProposalAdjustmentRequestDTO body,
      ServiceRequestModel request,
      Map<String, Long> requestedIds) {
    adjustmentPolicy
        .validate(body)
        .ifPresent(
            violation -> {
              throw ApiProblemException.unprocessable(messageKey(violation));
            });
    if (body.suggestion() == null || body.suggestion().students() == null) {
      return;
    }
    List<ProposalItemRequestDTO> students = body.suggestion().students();
    if (!students.stream()
        .allMatch(student -> requestedIds.containsKey(student.dependentToken()))) {
      throw ApiProblemException.unprocessable("proposal.adjustment.student.not_in_proposal");
    }
    students.forEach(student -> schedules.ensureValid(student.slots()));
    ensureOnlyRequestedLegs(request, requestedIds, students);
  }

  String messageKey(ProposalAdjustmentViolation violation) {
    return switch (violation) {
      case SUGGESTION_REQUIRED -> "proposal.adjustment.suggestion.required";
      case SUGGESTION_MISMATCH -> "proposal.adjustment.suggestion.mismatch";
      case NOTE_REQUIRED -> "proposal.adjustment.note.required";
      case STUDENT_REPEATED -> "proposal.adjustment.student.repeated";
    };
  }

  // The suggestion has to fit the other terms of the proposal, or the driver could not send it.
  void ensureAcceptableTerms(
      ProposalModel proposal, ProposalAdjustmentModel.@Nullable Suggestion suggestion) {
    if (suggestion instanceof ProposalAdjustmentModel.Suggestion.Period period) {
      ensureValidTerms(
          period.startsOn(),
          period.endsOn(),
          proposal.getTotalAmount(),
          proposal.getInstallments());
    } else if (suggestion
        instanceof ProposalAdjustmentModel.Suggestion.Installments(Integer installments)) {
      ensureValidTerms(
          proposal.getStartsOn(), proposal.getEndsOn(), proposal.getTotalAmount(), installments);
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
      case PERIOD_INVALID -> "proposal.period.invalid";
      case PERIOD_TOO_LONG -> "proposal.period.too_long";
      case INSTALLMENT_BELOW_ONE_CENT -> "proposal.installments.below_one_cent";
    };
  }

  // A dependent removed since the request still counts for the match; it is refused on its own.
  Map<String, Long> requireItemsCoveringTheRequest(
      ServiceRequestModel request, List<ProposalItemRequestDTO> items) {
    List<Long> requestedIds =
        request.getItems().stream().map(item -> item.getDependentId()).toList();
    Map<String, Long> idsByToken = dependentIdsByToken(request);
    List<String> offered = items.stream().map(item -> item.dependentToken()).toList();
    boolean sameDependents =
        offered.size() == idsByToken.size() && Set.copyOf(offered).equals(idsByToken.keySet());
    if (!sameDependents) {
      throw ApiProblemException.unprocessable("proposal.items.mismatch");
    }
    if (dependents.findAllById(requestedIds).size() < requestedIds.size()) {
      throw ApiProblemException.unprocessable("proposal.item.dependent_unavailable");
    }
    return idsByToken;
  }

  Map<String, Long> dependentIdsByToken(ServiceRequestModel request) {
    return dependents
        .findTokensByIdIn(request.getItems().stream().map(item -> item.getDependentId()).toList())
        .stream()
        .collect(Collectors.toMap(row -> row.getToken(), row -> row.getId()));
  }

  void ensureOnlyRequestedLegs(
      ServiceRequestModel request,
      Map<String, Long> requestedIds,
      List<ProposalItemRequestDTO> items) {
    if (!slotsPolicy.offersOnlyRequestedLegs(request, requestedIds, items)) {
      throw ApiProblemException.unprocessable("proposal.slots.not_requested");
    }
  }

  VehicleModel requireOwnActiveVehicle(DriverModel driver, String vehicleToken) {
    return vehicles
        .findByToken(vehicleToken)
        .filter(vehicle -> vehicle.isActive())
        .filter(vehicle -> vehicle.getDriver().getId().equals(driver.getId()))
        .orElseThrow(() -> ApiProblemException.notFound("proposal.vehicle.not_found"));
  }

  ProposalModel newProposal(
      ProposalCreateRequestDTO body,
      ServiceRequestModel request,
      VehicleModel vehicle,
      Optional<ProposalModel> latest,
      Map<String, Long> requestedIds,
      Instant now) {
    ProposalModel proposal = new ProposalModel();
    proposal.setClientDriver(request.getClientDriver());
    proposal.setServiceRequest(request);
    proposal.setVersion(latest.map(previous -> previous.getVersion() + 1).orElse(1));
    proposal.setParentProposalId(latest.map(previous -> previous.getId()).orElse(null));
    proposal.setStatus(ProposalStatus.SENT);
    int validDays = body.validDays() == null ? DEFAULT_VALID_DAYS : body.validDays();
    proposal.setValidUntil(now.plus(Duration.ofDays(validDays)));
    proposal.setStartsOn(body.startsOn());
    proposal.setEndsOn(body.endsOn());
    proposal.setTotalAmount(body.totalAmount());
    proposal.setInstallments(body.installments());
    proposal.setDueDay(body.dueDay());
    proposal.setEnrollmentFee(body.enrollmentFee());
    proposal.setAdjustmentPolicy(body.adjustmentPolicy());
    proposal.setCancellationPolicy(body.cancellationPolicy());
    proposal.setVehicleId(vehicle.getId());
    proposal.setSnapshot(mapper.toSnapshot(vehicle));
    proposal.setMessage(StringUtils.hasText(body.message()) ? body.message().strip() : null);
    for (ProposalItemRequestDTO item : body.items()) {
      proposal.addItem(
          mapper.toItemModel(
              requestedIds.get(item.dependentToken()), schedules.create(item.slots())));
    }
    return proposal;
  }

  // The pair's SENT index and the request's version index decide the race between two versions
  // sent at once, which the reads above cannot see.
  <T> T keepingOneSentPerPair(Supplier<T> write) {
    try {
      return write.get();
    } catch (DataIntegrityViolationException concurrentVersion) {
      throw ApiProblemException.conflict("proposal.sent_conflict");
    }
  }

  SchoolTransportCredentialsDTO ensureStillHolds(
      ProposalModel proposal, ServiceRequestModel request) {
    // The link before the dependents, the order the admin's contract creation takes.
    links.lockByToken(proposal.getClientDriver().getToken());
    List<Long> dependentIds =
        request.getItems().stream().map(item -> item.getDependentId()).toList();
    List<DependentModel> current = dependents.lockByIdIn(dependentIds);
    VehicleModel vehicle = vehicles.lockById(proposal.getVehicleId()).orElse(null);
    Map<Long, AddressModel> pickups =
        indexBy(
            addresses.findAllById(
                current.stream().map(dependent -> dependent.getAddressId()).toList()),
            address -> address.getId());
    SchoolTransportCredentialsDTO credentials =
        credentialsOf(proposal.getClientDriver().getDriver().getId(), proposal.getVehicleId());
    boolean changed =
        !acceptancePolicy
            .findChanges(
                request,
                proposal,
                current,
                pickups,
                schoolDays.findByDependentIdIn(dependentIds),
                vehicle,
                proposal.getClientDriver().getDriver())
            .isEmpty();
    if (changed) {
      throw ApiProblemException.conflict("proposal.accept.stale");
    }
    if (!credentials.satisfied()) {
      throw ApiProblemException.conflict("proposal.accept.driver_pending");
    }
    return credentials;
  }

  // The contract qualifies the client by their personal address, which they may clear after
  // sending the request.
  void ensureClientAddress(ClientModel client) {
    if (client.getUser().getAddressId() == null) {
      throw ApiProblemException.unprocessable("proposal.accept.client_address_required");
    }
  }

  void ensureChildDataConsent(ProposalAcceptRequestDTO request) {
    if (request == null || !Boolean.TRUE.equals(request.childDataConsent())) {
      throw ApiProblemException.badRequest("proposal.accept.consent_required")
          .withProperty("field", "childDataConsent");
    }
  }

  ContractGenerationRequestDTO generationRequestOf(
      ProposalModel proposal,
      SchoolTransportCredentialsDTO credentials,
      Instant acceptedAt,
      boolean digitalSignature) {
    ProposalModel.Snapshot.Vehicle offered = proposal.getSnapshot().vehicle();
    return new ContractGenerationRequestDTO(
        proposal.getClientDriver().getToken(),
        proposal.getStartsOn(),
        proposal.getEndsOn(),
        proposal.getTotalAmount(),
        proposal.getInstallments(),
        proposal.getDueDay(),
        proposal.getEnrollmentFee(),
        proposal.getAdjustmentPolicy(),
        proposal.getCancellationPolicy(),
        proposal.getVehicleId(),
        new ContractGenerationRequestDTO.Vehicle(
            offered.plate(),
            offered.brand(),
            offered.model(),
            offered.manufactureYear(),
            offered.color(),
            offered.capacity()),
        proposal.getItems().stream()
            .sorted(Comparator.comparing(item -> item.getId()))
            .map(
                item ->
                    new ContractGenerationRequestDTO.Item(
                        Objects.requireNonNull(item.getDependentId()), slotsOf(item.getSchedule())))
            .toList(),
        credentials.credentials(),
        new ContractGenerationRequestDTO.Proposal(
            proposal.getToken(), proposal.getVersion(), acceptedAt),
        acceptedAt,
        digitalSignature);
  }

  List<ScheduleSlotRequestDTO> slotsOf(ScheduleModel schedule) {
    return schedule.getSlots().stream()
        .map(
            slot ->
                new ScheduleSlotRequestDTO(
                    slot.getWeekday(), slot.getLeg(), slot.getShift(), slot.getPickupTime()))
        .toList();
  }

  void ensureCurrent(ProposalModel proposal) {
    if (proposal.getStatus() != ProposalStatus.SENT) {
      throw ApiProblemException.conflict("proposal.not_current");
    }
  }

  void ensureNotExpired(ProposalModel proposal, Instant now) {
    if (!proposal.getValidUntil().isAfter(now)) {
      throw ApiProblemException.conflict("proposal.expired");
    }
  }

  void ensureChanged(int changedRows, String key) {
    if (changedRows == 0) {
      throw ApiProblemException.conflict(key);
    }
  }

  String driverUidOf(ProposalModel proposal) {
    return proposal.getClientDriver().getDriver().getUser().getToken();
  }

  @Nullable String noteOf(ProposalDeclineRequestDTO body) {
    String note = body.note();
    return StringUtils.hasText(note) ? note.strip() : null;
  }

  ProposalResponseDTO toClientResponse(ProposalModel proposal) {
    ServiceRequestModel request = requireRequestWithItems(proposal);
    Related related = relatedTo(request, List.of(proposal));
    return mapper.toClientResponse(
        proposal,
        request,
        related.dependentTokens(),
        related.schoolAddresses(),
        pickupAddressesOf(request),
        related.adjustmentsOf(proposal),
        related.contractTokenOf(proposal),
        pendingCredentialsOf(proposal));
  }

  ProposalResponseDTO toDriverResponse(ProposalModel proposal) {
    ServiceRequestModel request = requireRequestWithItems(proposal);
    Related related = relatedTo(request, List.of(proposal));
    return mapper.toDriverResponse(
        proposal,
        request,
        related.dependentTokens(),
        related.schoolAddresses(),
        today(),
        related.adjustmentsOf(proposal),
        vehicleTokensOf(List.of(proposal)).get(proposal.getVehicleId()),
        related.contractTokenOf(proposal),
        pendingCredentialsOf(proposal));
  }

  // Only the proposal still open to an accept waits for the driver's credentials.
  List<PendingCredentialResponseDTO> pendingCredentialsOf(ProposalModel proposal) {
    if (proposal.getStatus() != ProposalStatus.SENT) {
      return List.of();
    }
    return mapper.toPendingCredentials(
        credentialsOf(proposal.getClientDriver().getDriver().getId(), proposal.getVehicleId()));
  }

  Map<Long, String> vehicleTokensOf(List<ProposalModel> loaded) {
    if (loaded.isEmpty()) {
      return Map.of();
    }
    return vehicles
        .findTokensByIdIn(
            loaded.stream().map(proposal -> proposal.getVehicleId()).distinct().toList())
        .stream()
        .collect(Collectors.toMap(row -> row.getId(), row -> row.getToken()));
  }

  Related relatedTo(ServiceRequestModel request, List<ProposalModel> loaded) {
    List<Long> dependentIds =
        request.getItems().stream().map(item -> item.getDependentId()).distinct().toList();
    Map<Long, String> tokens =
        dependentIds.isEmpty()
            ? Map.of()
            : dependents.findTokensByIdIn(dependentIds).stream()
                .collect(Collectors.toMap(row -> row.getId(), row -> row.getToken()));
    Map<Long, AddressResponseDTO> schoolAddresses = schoolAddressesOf(request);
    Map<Long, List<ProposalAdjustmentModel>> adjustmentsByProposal =
        loaded.isEmpty()
            ? Map.of()
            : adjustments
                .findByProposalIdInOrderByCreatedAtAscIdAsc(
                    loaded.stream().map(proposal -> proposal.getId()).toList())
                .stream()
                .collect(Collectors.groupingBy(adjustment -> adjustment.getProposalId()));
    return new Related(tokens, schoolAddresses, adjustmentsByProposal, contractTokensOf(loaded));
  }

  Map<Long, AddressResponseDTO> schoolAddressesOf(ServiceRequestModel request) {
    List<Long> schoolIds =
        request.getItems().stream()
            .map(item -> item.getSchoolId())
            .filter(Objects::nonNull)
            .distinct()
            .toList();
    return schoolService.findAddressesBySchoolIds(schoolIds);
  }

  Map<Long, AddressResponseDTO> pickupAddressesOf(ServiceRequestModel request) {
    List<Long> dependentIds =
        request.getItems().stream()
            .map(item -> item.getDependentId())
            .filter(Objects::nonNull)
            .distinct()
            .toList();
    if (dependentIds.isEmpty()) {
      return Map.of();
    }
    List<DependentRepository.IdAndAddressId> rows = dependents.findAddressIdsByIdIn(dependentIds);
    List<Long> addressIds =
        rows.stream().map(row -> row.getAddressId()).filter(Objects::nonNull).distinct().toList();
    if (addressIds.isEmpty()) {
      return Map.of();
    }
    Map<Long, AddressResponseDTO> addressesById = addressService.toResponsesByIds(addressIds);
    Map<Long, AddressResponseDTO> addressesByDependent = new HashMap<>();
    for (DependentRepository.IdAndAddressId row : rows) {
      Long addressId = row.getAddressId();
      if (addressId == null) {
        continue;
      }
      AddressResponseDTO address = addressesById.get(addressId);
      if (address != null) {
        addressesByDependent.put(row.getId(), address);
      }
    }
    return addressesByDependent;
  }

  LocalDate today() {
    return LocalDate.now(TripService.SERVICE_ZONE);
  }

  Map<Long, String> contractTokensOf(List<ProposalModel> loaded) {
    List<Long> contractIds =
        loaded.stream()
            .map(proposal -> proposal.getResultingContractId())
            .filter(id -> id != null)
            .toList();
    if (contractIds.isEmpty()) {
      return Map.of();
    }
    return contracts.findTokensByIdIn(contractIds).stream()
        .collect(Collectors.toMap(row -> row.getId(), row -> row.getToken()));
  }

  ServiceRequestModel requireRequestWithItems(ProposalModel proposal) {
    return requests.findWithItemsByIdIn(List.of(proposal.getServiceRequest().getId())).stream()
        .findFirst()
        .orElseThrow(() -> ApiProblemException.notFound("service_request.not_found"));
  }

  <K, V> Map<K, V> indexBy(Collection<V> values, Function<V, K> key) {
    return values.stream().collect(Collectors.toMap(key, value -> value));
  }

  ClientModel requireCallerClient(String callerUid) {
    UserModel caller = users.requireByTokenAndType(callerUid, UserType.CLIENT);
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

  ServiceRequestModel requireRequestOfDriver(DriverModel driver, String requestToken) {
    return requests
        .findByTokenAndDriverId(requestToken, driver.getId())
        .orElseThrow(() -> ApiProblemException.notFound("service_request.not_found"));
  }

  ProposalModel requireOfClient(ClientModel client, String token) {
    return proposals
        .findByTokenAndClientId(token, client.getId())
        .orElseThrow(() -> ApiProblemException.notFound("proposal.not_found"));
  }

  ProposalModel requireOfDriver(DriverModel driver, String token) {
    return proposals
        .findByTokenAndDriverId(token, driver.getId())
        .orElseThrow(() -> ApiProblemException.notFound("proposal.not_found"));
  }

  record Related(
      Map<Long, String> dependentTokens,
      Map<Long, AddressResponseDTO> schoolAddresses,
      Map<Long, List<ProposalAdjustmentModel>> adjustments,
      Map<Long, String> contractTokens) {
    List<ProposalAdjustmentModel> adjustmentsOf(ProposalModel proposal) {
      return adjustments.getOrDefault(proposal.getId(), List.of());
    }

    @Nullable String contractTokenOf(ProposalModel proposal) {
      Long contractId = proposal.getResultingContractId();
      return contractId == null ? null : contractTokens.get(contractId);
    }
  }
}
