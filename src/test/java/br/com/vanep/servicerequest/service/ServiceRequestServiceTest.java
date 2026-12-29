package br.com.vanep.servicerequest.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.address.model.AddressModel;
import br.com.vanep.address.repository.AddressRepository;
import br.com.vanep.city.model.CityModel;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.enums.RelationshipStatus;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.service.ClientDriverService;
import br.com.vanep.contract.dto.ContractedSlotDTO;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.repository.ContractItemRepository;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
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
import br.com.vanep.proposal.dto.ProposalAdjustmentSuggestionDTO;
import br.com.vanep.proposal.dto.ProposalSummaryResponseDTO;
import br.com.vanep.proposal.enums.ProposalAdjustmentField;
import br.com.vanep.proposal.enums.ProposalStatus;
import br.com.vanep.proposal.mapper.ProposalMapper;
import br.com.vanep.proposal.model.ProposalAdjustmentModel;
import br.com.vanep.proposal.model.ProposalModel;
import br.com.vanep.proposal.repository.ProposalAdjustmentRepository;
import br.com.vanep.proposal.repository.ProposalRepository;
import br.com.vanep.schedule.mapper.ScheduleMapper;
import br.com.vanep.school.model.SchoolModel;
import br.com.vanep.school.repository.SchoolRepository;
import br.com.vanep.school.service.SchoolService;
import br.com.vanep.schooltransportcredential.dto.DriverVehicleDTO;
import br.com.vanep.schooltransportcredential.dto.SchoolTransportCredentialsDTO;
import br.com.vanep.schooltransportcredential.enums.CredentialRequirement;
import br.com.vanep.schooltransportcredential.service.SchoolTransportCredentialService;
import br.com.vanep.servicerequest.dto.ServiceRequestClientResponseDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestCreateRequestDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestDayRequestDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestDeclineRequestDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestDriverResponseDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestItemRequestDTO;
import br.com.vanep.servicerequest.dto.TakenSlotResponseDTO;
import br.com.vanep.servicerequest.enums.ServiceRequestDeclineReason;
import br.com.vanep.servicerequest.enums.ServiceRequestStatus;
import br.com.vanep.servicerequest.enums.ServiceRequestWithdrawalReason;
import br.com.vanep.servicerequest.event.ServiceRequestEvent;
import br.com.vanep.servicerequest.mapper.ServiceRequestMapper;
import br.com.vanep.servicerequest.model.ServiceRequestDayModel;
import br.com.vanep.servicerequest.model.ServiceRequestItemModel;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import br.com.vanep.servicerequest.repository.ServiceRequestRepository;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.shared.enums.SchoolShift;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.shared.mapper.InstallmentMapper;
import br.com.vanep.state.model.StateModel;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.service.UserService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ServiceRequestServiceTest {

  private static final SchoolTransportCredentialsDTO VALID_CREDENTIALS =
      new SchoolTransportCredentialsDTO(List.of(), Set.of(), Set.of());

  private static final String ANA_UID = "ana-uid";
  private static final String CARLOS_UID = "carlos-uid";
  private static final ConversationService.Pair ANA_AND_CARLOS =
      new ConversationService.Pair(10L, 20L);
  private static final LocalDate DESIRED_START = LocalDate.now().plusMonths(1);
  private static final LocalDate LUCAS_BIRTH_DATE = LocalDate.of(2016, 4, 2);
  private static final List<DayOfWeek> MONDAY_TO_FRIDAY =
      List.copyOf(EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY));

  @Mock private ServiceRequestRepository requests;
  @Mock private ProposalRepository proposals;
  @Mock private ProposalAdjustmentRepository adjustments;
  @Mock private ClientDriverService linkService;
  @Mock private ConversationService conversationService;
  @Mock private ContractRepository contracts;
  @Mock private ContractItemRepository contractItems;
  @Mock private ContractReadinessService readiness;
  @Mock private UserService users;
  @Mock private ClientRepository clients;
  @Mock private DriverRepository drivers;
  @Mock private DependentRepository dependents;
  @Mock private DependentSchoolDayRepository schoolDays;
  @Mock private SchoolRepository schools;
  @Mock private SchoolService schoolService;
  @Mock private AddressRepository addresses;
  @Mock private TransactionTemplate transactions;
  @Mock private ApplicationEventPublisher events;
  @Mock private DeadlineReminderService deadlineReminders;
  @Mock private SchoolTransportCredentialService credentials;

  @Captor private ArgumentCaptor<ServiceRequestModel> savedRequest;

  private ServiceRequestService service;
  private UserModel anaUser;
  private ClientModel ana;
  private DriverModel carlos;
  private ClientDriverModel link;
  private DependentModel lucas;
  private DependentModel marina;
  private List<DependentSchoolDayModel> grids;

  @BeforeEach
  void setUp() {
    service =
        new ServiceRequestService(
            requests,
            proposals,
            adjustments,
            linkService,
            conversationService,
            contracts,
            contractItems,
            readiness,
            users,
            clients,
            drivers,
            dependents,
            schoolDays,
            schools,
            schoolService,
            addresses,
            new ServiceRequestItemsPolicy(),
            new ServiceRequestSlotPolicy(),
            new ServiceRequestTransitionPolicy(),
            new ServiceRequestMapper(),
            new ProposalMapper(new ScheduleMapper(), new InstallmentMapper()),
            credentials,
            transactions,
            events,
            deadlineReminders,
            Clock.systemUTC());
    when(credentials.findCredentials(anyCollection(), any()))
        .thenAnswer(
            call ->
                call.<Collection<DriverVehicleDTO>>getArgument(0).stream()
                    .collect(Collectors.toMap(pair -> pair, pair -> VALID_CREDENTIALS)));
    when(transactions.execute(any()))
        .thenAnswer(call -> call.<TransactionCallback<?>>getArgument(0).doInTransaction(null));

    anaUser = user(1L, "Ana Souza", UserType.CLIENT);
    anaUser.setToken(ANA_UID);
    ana = new ClientModel();
    ana.setId(10L);
    ana.setToken("ana");
    ana.setUser(anaUser);
    when(users.requireByTokenAndType(ANA_UID, UserType.CLIENT)).thenReturn(anaUser);
    when(clients.findByUserId(1L)).thenReturn(Optional.of(ana));

    UserModel carlosUser = user(2L, "Carlos Pereira", UserType.DRIVER);
    carlosUser.setToken(CARLOS_UID);
    carlos = new DriverModel();
    carlos.setId(20L);
    carlos.setToken("carlos");
    carlos.setUser(carlosUser);
    carlos.setDisplayName(carlos.getUser().getName());
    carlos.setAvailable(true);
    when(drivers.findSearchableByToken("carlos")).thenReturn(Optional.of(carlos));
    when(users.requireByTokenAndType(CARLOS_UID, UserType.DRIVER)).thenReturn(carlosUser);
    when(drivers.findByUserId(2L)).thenReturn(Optional.of(carlos));

    link = new ClientDriverModel();
    link.setId(40L);
    link.setToken("link");
    link.setClient(ana);
    link.setDriver(carlos);
    link.setStatus(RelationshipStatus.PENDING);
    when(linkService.findOrCreateForRequest(ana, carlos)).thenReturn(link);
    ConversationModel conversation = new ConversationModel();
    conversation.setToken("conversation");
    when(conversationService.findOrCreateForRequest(ana, carlos)).thenReturn(conversation);
    when(conversationService.findTokensOfPairs(Set.of(ANA_AND_CARLOS)))
        .thenReturn(Map.of(ANA_AND_CARLOS, "conversation"));
    when(contracts.findStatusesByClientDriverId(40L)).thenReturn(List.of());
    when(requests.findByClientDriverIdAndStatusIn(40L, ServiceRequestStatus.OPEN_STATUSES))
        .thenReturn(Optional.empty());
    when(requests.countByClientIdAndStatusIn(10L, ServiceRequestStatus.OPEN_STATUSES))
        .thenReturn(0L);
    AtomicLong ids = new AtomicLong(100);
    when(requests.saveAndFlush(any()))
        .thenAnswer(
            call -> {
              ServiceRequestModel request = call.getArgument(0);
              request.setToken("request");
              request.getItems().forEach(item -> item.setId(ids.incrementAndGet()));
              return request;
            });

    SchoolModel school = new SchoolModel();
    school.setId(7L);
    school.setName("Escola Municipal");
    lucas = dependent(21L, "lucas", "Lucas Souza", LUCAS_BIRTH_DATE, 31L);
    marina = dependent(22L, "marina", "Marina Souza", LocalDate.of(2019, 9, 15), 32L);
    when(dependents.lockByTokenInAndClientId(List.of("lucas", "marina"), 10L))
        .thenReturn(List.of(lucas, marina));
    when(dependents.lockByTokenInAndClientId(List.of("lucas"), 10L)).thenReturn(List.of(lucas));
    when(schools.findAllById(any())).thenReturn(List.of(school));
    when(schoolService.findAddressesBySchoolIds(any())).thenReturn(Map.of());
    when(addresses.findAllById(any()))
        .thenReturn(List.of(address(31L, "Cambuí"), address(32L, null)));
    grids = new ArrayList<>();
    grids.addAll(
        grid(
            21L,
            SchoolShift.MORNING,
            SchoolShift.FULLTIME,
            SchoolShift.MORNING,
            SchoolShift.FULLTIME,
            SchoolShift.MORNING));
    grids.addAll(
        grid(
            22L,
            SchoolShift.MORNING,
            SchoolShift.MORNING,
            SchoolShift.MORNING,
            SchoolShift.MORNING,
            SchoolShift.MORNING));
    when(schoolDays.findByDependentIdIn(any())).thenReturn(grids);
    when(readiness.isReady(any(), any(), any())).thenReturn(true);
    when(contractItems.findContractedSlotsOfDependents(any(), any(), any())).thenReturn(List.of());
    when(linkService.lockByPair(ana, carlos)).thenReturn(Optional.empty());
  }

  @Test
  void sendsARequestForTwoSiblingsFromMondayToFriday() {
    Instant before = Instant.now();

    ServiceRequestClientResponseDTO response =
        service.send(
            ANA_UID,
            request(
                item("lucas", roundTrip(MONDAY_TO_FRIDAY)),
                item("marina", roundTrip(MONDAY_TO_FRIDAY))));

    assertThat(response.status()).isEqualTo(ServiceRequestStatus.OPEN);
    assertThat(response.expiresAt())
        .isCloseTo(before.plus(Duration.ofHours(72)), within(5, ChronoUnit.SECONDS));
    assertThat(response.clientDriverToken()).isEqualTo("link");
    assertThat(response.conversationToken()).isEqualTo("conversation");
    assertThat(response.items())
        .extracting(item -> item.dependentToken(), item -> item.days().size())
        .containsExactly(tuple("lucas", 5), tuple("marina", 5));
    verify(requests).saveAndFlush(savedRequest.capture());
    assertThat(savedRequest.getValue().getClientDriver()).isSameAs(link);
    assertThat(savedRequest.getValue().getDesiredStartDate()).isEqualTo(DESIRED_START);
    assertThat(savedRequest.getValue().getNotes()).isEqualTo("Portão azul");
    verify(deadlineReminders)
        .schedule(
            DeadlineKind.SERVICE_REQUEST,
            savedRequest.getValue().getToken(),
            savedRequest.getValue().getExpiresAt());
  }

  @Test
  void theRequestOpensTheConversationOnlyAfterItIsStored() {
    service.send(ANA_UID, request(item("lucas", mondayRoundTrip())));

    InOrder order = inOrder(requests, conversationService);
    order.verify(requests).saveAndFlush(any());
    order.verify(conversationService).findOrCreateForRequest(ana, carlos);
  }

  @Test
  void eachItemCopiesTheDependentSchoolAndPickupAndKeepsTheIds() {
    service.send(ANA_UID, request(item("lucas", roundTrip(List.of(DayOfWeek.MONDAY)))));

    verify(requests).saveAndFlush(savedRequest.capture());
    ServiceRequestItemModel item = savedRequest.getValue().getItems().iterator().next();
    assertThat(item.getDependentId()).isEqualTo(21L);
    assertThat(item.getSchoolId()).isEqualTo(7L);
    assertThat(item.getPickupCityId()).isEqualTo(30L);
    assertThat(item.getSnapshot())
        .isEqualTo(
            new ServiceRequestItemModel.Snapshot(
                ServiceRequestItemModel.Snapshot.CURRENT_VERSION,
                new ServiceRequestItemModel.Snapshot.Dependent("Lucas Souza", LUCAS_BIRTH_DATE),
                new ServiceRequestItemModel.Snapshot.School("Escola Municipal"),
                new ServiceRequestItemModel.Snapshot.Pickup("Campinas", "SP", "Cambuí")));
  }

  @Test
  void eachDayCopiesThePeriodOfTheGridWithTheLegsTheClientSent() {
    service.send(
        ANA_UID,
        request(
            item(
                "lucas",
                List.of(
                    day(DayOfWeek.TUESDAY, true, true),
                    day(DayOfWeek.WEDNESDAY, true, false),
                    day(DayOfWeek.MONDAY, true, true)))));

    verify(requests).saveAndFlush(savedRequest.capture());
    assertThat(savedRequest.getValue().getItems().iterator().next().getDays())
        .extracting(
            day -> day.getWeekday(),
            day -> day.getSchoolShift(),
            day -> day.isNeedsOutbound(),
            day -> day.isNeedsReturn())
        .containsExactlyInAnyOrder(
            tuple(DayOfWeek.MONDAY, SchoolShift.MORNING, true, true),
            tuple(DayOfWeek.TUESDAY, SchoolShift.FULLTIME, true, true),
            tuple(DayOfWeek.WEDNESDAY, SchoolShift.MORNING, true, false));
  }

  @Test
  void changingTheGridAfterSendingDoesNotChangeTheRequest() {
    service.send(ANA_UID, request(item("lucas", List.of(day(DayOfWeek.THURSDAY, true, true)))));
    grids.forEach(day -> day.setSchoolShift(SchoolShift.NIGHT));

    verify(requests).saveAndFlush(savedRequest.capture());
    assertThat(savedRequest.getValue().getItems().iterator().next().getDays())
        .extracting(day -> day.getSchoolShift())
        .containsExactly(SchoolShift.FULLTIME);
  }

  @Test
  void theDependentsOfTheRequestAreLockedNotJustRead() {
    service.send(ANA_UID, request(item("lucas", List.of(day(DayOfWeek.MONDAY, true, true)))));

    verify(dependents).lockByTokenInAndClientId(List.of("lucas"), 10L);
    verify(dependents, never()).findByToken(anyString());
  }

  @Test
  void anUnknownInactiveOrUnapprovedDriverIsNotFound() {
    assertRefused(
        () ->
            service.send(
                ANA_UID,
                new ServiceRequestCreateRequestDTO(
                    "ghost", DESIRED_START, null, List.of(item("lucas", mondayRoundTrip())))),
        HttpStatus.NOT_FOUND,
        "service_request.driver.not_found");
    assertNothingWritten();
  }

  @Test
  void aDriverWhoTakesNoNewStudentsIsRefused() {
    carlos.setAvailable(false);

    assertRefused(
        () -> service.send(ANA_UID, request(item("lucas", mondayRoundTrip()))),
        HttpStatus.UNPROCESSABLE_CONTENT,
        "service_request.driver.not_available");
    assertNothingWritten();
  }

  @Test
  void aDependentOfAnotherClientIsNotFound() {
    when(dependents.lockByTokenInAndClientId(List.of("lucas", "stranger"), 10L))
        .thenReturn(List.of(lucas));

    assertRefused(
        () ->
            service.send(
                ANA_UID,
                request(item("lucas", mondayRoundTrip()), item("stranger", mondayRoundTrip()))),
        HttpStatus.NOT_FOUND,
        "service_request.dependent.not_found");
    assertNothingWritten();
  }

  @Test
  void aWeekdayOutsideTheGridIsRefused() {
    assertRefused(
        () ->
            service.send(
                ANA_UID, request(item("lucas", List.of(day(DayOfWeek.SATURDAY, true, true))))),
        HttpStatus.UNPROCESSABLE_CONTENT,
        "service_request.day.no_school");
    assertNothingWritten();
  }

  @Test
  void missingContractDataIsRefusedBeforeTheLinkExists() {
    when(readiness.isReady(eq(anaUser), eq(List.of(lucas)), any())).thenReturn(false);

    assertRefused(
        () -> service.send(ANA_UID, request(item("lucas", mondayRoundTrip()))),
        HttpStatus.UNPROCESSABLE_CONTENT,
        "service_request.not_ready");
    assertNothingWritten();
  }

  @Test
  void aBlockedLinkIsRefused() {
    link.setStatus(RelationshipStatus.BLOCKED);

    assertRefused(
        () -> service.send(ANA_UID, request(item("lucas", mondayRoundTrip()))),
        HttpStatus.UNPROCESSABLE_CONTENT,
        "service_request.link.blocked");
    verify(requests, never()).saveAndFlush(any());
  }

  @Test
  void aPairWithAContractInProgressIsRefused() {
    for (ContractStatus status :
        List.of(
            ContractStatus.AWAITING_SIGNATURES,
            ContractStatus.SIGNED,
            ContractStatus.ACTIVE,
            ContractStatus.SUSPENDED)) {
      when(contracts.findStatusesByClientDriverId(40L))
          .thenReturn(List.of(ContractStatus.ENDED, status));

      assertRefused(
          () -> service.send(ANA_UID, request(item("lucas", mondayRoundTrip()))),
          HttpStatus.UNPROCESSABLE_CONTENT,
          "service_request.link.has_contract");
    }
    verify(requests, never()).saveAndFlush(any());
  }

  @Test
  void aPairWhoseContractsEndedCanAskAgain() {
    when(contracts.findStatusesByClientDriverId(40L))
        .thenReturn(List.of(ContractStatus.ENDED, ContractStatus.CANCELLED));

    service.send(ANA_UID, request(item("lucas", mondayRoundTrip())));

    verify(requests).saveAndFlush(any());
  }

  @Test
  void aSecondOpenRequestOfThePairIsAConflict() {
    when(requests.findByClientDriverIdAndStatusIn(40L, ServiceRequestStatus.OPEN_STATUSES))
        .thenReturn(Optional.of(new ServiceRequestModel()));

    assertRefused(
        () -> service.send(ANA_UID, request(item("lucas", mondayRoundTrip()))),
        HttpStatus.CONFLICT,
        "service_request.open_exists");
    verify(requests, never()).saveAndFlush(any());
    verifyNoInteractions(conversationService);
  }

  @Test
  void aConcurrentRequestThatWinsThePairIndexIsAConflict() {
    doThrow(new DataIntegrityViolationException("service_request_client_driver_open_key"))
        .when(requests)
        .saveAndFlush(any());

    assertRefused(
        () -> service.send(ANA_UID, request(item("lucas", mondayRoundTrip()))),
        HttpStatus.CONFLICT,
        "service_request.open_exists");
    verifyNoInteractions(conversationService);
  }

  @Test
  void aConcurrentFirstRequestThatWinsTheLinkIsAConflict() {
    when(linkService.findOrCreateForRequest(ana, carlos))
        .thenThrow(new DataIntegrityViolationException("client_driver_pair_active_key"));

    assertRefused(
        () -> service.send(ANA_UID, request(item("lucas", mondayRoundTrip()))),
        HttpStatus.CONFLICT,
        "service_request.open_exists");
    verify(requests, never()).saveAndFlush(any());
  }

  @Test
  void theFifthOpenRequestPassesAndTheSixthIsRefused() {
    when(requests.countByClientIdAndStatusIn(10L, ServiceRequestStatus.OPEN_STATUSES))
        .thenReturn(4L);
    service.send(ANA_UID, request(item("lucas", mondayRoundTrip())));
    verify(requests).saveAndFlush(any());

    when(requests.countByClientIdAndStatusIn(10L, ServiceRequestStatus.OPEN_STATUSES))
        .thenReturn(5L);
    assertRefused(
        () -> service.send(ANA_UID, request(item("lucas", mondayRoundTrip()))),
        HttpStatus.UNPROCESSABLE_CONTENT,
        "service_request.open_limit");
  }

  @Test
  void theSameDependentTwiceIsABadRequestBeforeAnyLookup() {
    assertRefused(
        () ->
            service.send(
                ANA_UID,
                request(item("lucas", mondayRoundTrip()), item("lucas", mondayRoundTrip()))),
        HttpStatus.BAD_REQUEST,
        "service_request.item.dependent_duplicate");
    verifyNoInteractions(drivers, dependents, linkService);
  }

  @Test
  void theSameWeekdayTwiceInAnItemIsABadRequest() {
    assertRefused(
        () ->
            service.send(
                ANA_UID,
                request(
                    item(
                        "lucas",
                        List.of(
                            day(DayOfWeek.MONDAY, true, false),
                            day(DayOfWeek.MONDAY, false, true))))),
        HttpStatus.BAD_REQUEST,
        "service_request.day.weekday_duplicate");
    assertNothingWritten();
  }

  @Test
  void aDayWithNeitherLegIsABadRequest() {
    assertRefused(
        () ->
            service.send(
                ANA_UID, request(item("lucas", List.of(day(DayOfWeek.MONDAY, false, false))))),
        HttpStatus.BAD_REQUEST,
        "service_request.day.leg_required");
    assertNothingWritten();
  }

  @Test
  void aCallerOfTheWrongTypeIsForbiddenAndNothingIsRead() {
    when(users.requireByTokenAndType(CARLOS_UID, UserType.CLIENT))
        .thenThrow(ApiProblemException.forbidden("user.type.forbidden"));

    assertRefused(
        () -> service.send(CARLOS_UID, request(item("lucas", mondayRoundTrip()))),
        HttpStatus.FORBIDDEN,
        "user.type.forbidden");
    verifyNoInteractions(drivers, dependents, linkService, requests);
  }

  @Test
  void sendingForAContractedSlotIsRefusedBeforeCreatingLinkOrConversation() {
    when(contractItems.findContractedSlotsOfDependents(
            List.of(21L), ContractStatus.SIGNED_AND_NOT_ENDED, DESIRED_START))
        .thenReturn(
            List.of(
                new ContractedSlotDTO(21L, DayOfWeek.MONDAY, RouteLeg.OUTBOUND, DESIRED_START)));

    assertThatThrownBy(() -> service.send(ANA_UID, request(item("lucas", mondayRoundTrip()))))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            error -> {
              assertThat(error.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
              assertThat(error.getCode()).isEqualTo("service_request.item.slot_taken");
              assertThat(error.getBody().getProperties())
                  .containsEntry(
                      "takenSlots",
                      List.of(
                          new TakenSlotResponseDTO("lucas", DayOfWeek.MONDAY, RouteLeg.OUTBOUND)));
            });

    InOrder order = inOrder(dependents, contractItems);
    order.verify(dependents).lockByTokenInAndClientId(List.of("lucas"), 10L);
    order
        .verify(contractItems)
        .findContractedSlotsOfDependents(
            List.of(21L), ContractStatus.SIGNED_AND_NOT_ENDED, DESIRED_START);
    verify(linkService, never()).findOrCreateForRequest(any(), any());
    verify(requests, never()).saveAndFlush(any());
    verifyNoInteractions(conversationService);
  }

  @Test
  void anExistingContractWithTheSameDriverStillFailsWithHasContractBeforeSlotCheck() {
    when(linkService.lockByPair(ana, carlos)).thenReturn(Optional.of(link));
    when(contracts.findStatusesByClientDriverId(40L)).thenReturn(List.of(ContractStatus.ACTIVE));
    when(contractItems.findContractedSlotsOfDependents(
            List.of(21L), ContractStatus.SIGNED_AND_NOT_ENDED, DESIRED_START))
        .thenReturn(
            List.of(
                new ContractedSlotDTO(21L, DayOfWeek.MONDAY, RouteLeg.OUTBOUND, DESIRED_START)));

    assertRefused(
        () -> service.send(ANA_UID, request(item("lucas", mondayRoundTrip()))),
        HttpStatus.UNPROCESSABLE_CONTENT,
        "service_request.link.has_contract");
    verify(dependents, never()).lockByTokenInAndClientId(any(), anyLong());
    verify(contractItems, never()).findContractedSlotsOfDependents(any(), any(), any());
    verify(linkService, never()).findOrCreateForRequest(any(), any());
  }

  @Test
  void anExistingBlockedLinkFailsBeforeLockingDependentsOrCheckingSlots() {
    link.setStatus(RelationshipStatus.BLOCKED);
    when(linkService.lockByPair(ana, carlos)).thenReturn(Optional.of(link));
    when(contractItems.findContractedSlotsOfDependents(
            List.of(21L), ContractStatus.SIGNED_AND_NOT_ENDED, DESIRED_START))
        .thenReturn(
            List.of(
                new ContractedSlotDTO(21L, DayOfWeek.MONDAY, RouteLeg.OUTBOUND, DESIRED_START)));

    assertRefused(
        () -> service.send(ANA_UID, request(item("lucas", mondayRoundTrip()))),
        HttpStatus.UNPROCESSABLE_CONTENT,
        "service_request.link.blocked");
    verify(dependents, never()).lockByTokenInAndClientId(any(), anyLong());
    verify(contractItems, never()).findContractedSlotsOfDependents(any(), any(), any());
    verify(linkService, never()).findOrCreateForRequest(any(), any());
  }

  @Test
  void anExistingPendingLinkIsLockedOnceBeforeDependentsAndNotRecheckedOrRecreated() {
    when(linkService.lockByPair(ana, carlos)).thenReturn(Optional.of(link));

    service.send(ANA_UID, request(item("lucas", mondayRoundTrip())));

    InOrder order = inOrder(linkService, dependents, contractItems);
    order.verify(linkService).lockByPair(ana, carlos);
    order.verify(dependents).lockByTokenInAndClientId(List.of("lucas"), 10L);
    order
        .verify(contractItems)
        .findContractedSlotsOfDependents(
            List.of(21L), ContractStatus.SIGNED_AND_NOT_ENDED, DESIRED_START);
    verify(contracts, times(1)).findStatusesByClientDriverId(40L);
    verify(linkService, never()).findOrCreateForRequest(any(), any());
  }

  @Test
  void theClientReadsTheRequestWithTheDependentTokensInOneQuery() {
    ServiceRequestModel stored = storedRequest(ServiceRequestStatus.OPEN);
    when(requests.findByTokenAndClientId("request", 10L)).thenReturn(Optional.of(stored));
    when(dependents.findTokensByIdIn(List.of(21L))).thenReturn(List.of(new TokenRow(21L, "lucas")));

    ServiceRequestClientResponseDTO response = service.findForClient(ANA_UID, "request");

    assertThat(response.conversationToken()).isEqualTo("conversation");
    assertThat(response.items())
        .extracting(item -> item.dependentToken(), item -> item.dependentName())
        .containsExactly(tuple("lucas", "Lucas Souza"));
  }

  @Test
  void aTokenOfAnotherClientsRequestIsNotFound() {
    when(requests.findByTokenAndClientId("theirs", 10L)).thenReturn(Optional.empty());

    assertRefused(
        () -> service.findForClient(ANA_UID, "theirs"),
        HttpStatus.NOT_FOUND,
        "service_request.not_found");
  }

  @Test
  void theDriverReadsTheRestrictedView() {
    ServiceRequestModel stored = storedRequest(ServiceRequestStatus.OPEN);
    when(requests.findByTokenAndDriverId("request", 20L)).thenReturn(Optional.of(stored));
    when(dependents.findTokensByIdIn(List.of(21L))).thenReturn(List.of(new TokenRow(21L, "lucas")));

    ServiceRequestDriverResponseDTO response = service.findForDriver(CARLOS_UID, "request");

    assertThat(response.clientFirstName()).isEqualTo("Ana");
    assertThat(response.conversationToken()).isEqualTo("conversation");
    assertThat(response.items())
        .extracting(item -> item.dependentToken(), item -> item.dependentFirstName())
        .containsExactly(tuple("lucas", "Lucas"));
  }

  @Test
  void aTokenOfAnotherDriversRequestIsNotFound() {
    when(requests.findByTokenAndDriverId("theirs", 20L)).thenReturn(Optional.empty());

    assertRefused(
        () -> service.findForDriver(CARLOS_UID, "theirs"),
        HttpStatus.NOT_FOUND,
        "service_request.not_found");
  }

  @Test
  void theClientListsAPageWithTheItemsAndTokensReadOncePerPage() {
    ServiceRequestModel first = storedRequest(ServiceRequestStatus.OPEN);
    ServiceRequestModel second = storedRequest(ServiceRequestStatus.EXPIRED);
    second.setId(61L);
    Pageable pageable = PageRequest.of(0, 20);
    when(requests.findPageByClientIdAndStatusIn(
            10L, EnumSet.allOf(ServiceRequestStatus.class), pageable))
        .thenReturn(new PageImpl<>(List.of(first, second), pageable, 2));
    when(requests.findWithItemsByIdIn(List.of(60L, 61L))).thenReturn(List.of(second, first));
    when(dependents.findTokensByIdIn(List.of(21L))).thenReturn(List.of(new TokenRow(21L, "lucas")));

    Page<ServiceRequestClientResponseDTO> page =
        service.findPageForClient(ANA_UID, null, null, null, pageable);

    assertThat(page.getContent())
        .extracting(response -> response.status())
        .containsExactly(ServiceRequestStatus.OPEN, ServiceRequestStatus.EXPIRED);
    assertThat(page.getContent()).allMatch(response -> response.currentProposal() == null);
    assertThat(page.getContent())
        .allMatch(response -> "conversation".equals(response.conversationToken()));
    verify(dependents).findTokensByIdIn(List.of(21L));
    verify(conversationService).findTokensOfPairs(Set.of(ANA_AND_CARLOS));
    verify(proposals, never()).findCurrentByServiceRequestIdIn(any());
  }

  @Test
  void theListCarriesTheCurrentProposalOfAnsweredRequestsFromOneQuery() {
    ServiceRequestModel open = storedRequest(ServiceRequestStatus.OPEN);
    ServiceRequestModel answered = storedRequest(ServiceRequestStatus.ANSWERED);
    answered.setId(61L);
    Pageable pageable = PageRequest.of(0, 20);
    when(requests.findPageByDriverIdAndStatusIn(
            20L, EnumSet.allOf(ServiceRequestStatus.class), pageable))
        .thenReturn(new PageImpl<>(List.of(open, answered), pageable, 2));
    when(requests.findWithItemsByIdIn(List.of(60L, 61L))).thenReturn(List.of(open, answered));
    ProposalAdjustmentModel price = new ProposalAdjustmentModel();
    price.setProposalId(71L);
    price.setField(ProposalAdjustmentField.PRICE);
    price.setSuggestion(new ProposalAdjustmentModel.Suggestion.Price(new BigDecimal("300.00")));
    when(adjustments.findByProposalIdInAndAnsweredAtIsNullOrderByCreatedAtAscIdAsc(List.of(71L)))
        .thenReturn(List.of(price));
    when(proposals.findCurrentByServiceRequestIdIn(List.of(61L)))
        .thenReturn(
            List.of(
                new SummaryRow(
                    71L, 61L, "proposal", 2, ProposalStatus.SENT, new BigDecimal("1000.00"), 3)));

    Page<ServiceRequestDriverResponseDTO> page =
        service.findPageForDriver(CARLOS_UID, null, null, pageable);

    assertThat(page.getContent().getFirst().currentProposal()).isNull();
    assertThat(page.getContent())
        .allMatch(response -> "conversation".equals(response.conversationToken()));
    ProposalSummaryResponseDTO current = page.getContent().get(1).currentProposal();
    assertThat(current.token()).isEqualTo("proposal");
    assertThat(current.version()).isEqualTo(2);
    assertThat(current.installmentAmount()).isEqualByComparingTo("333.33");
    assertThat(current.startsOn()).isEqualTo(LocalDate.of(2027, 2, 1));
    assertThat(current.pendingAdjustments())
        .extracting(adjustment -> adjustment.field(), adjustment -> adjustment.suggestion())
        .containsExactly(
            tuple(
                ProposalAdjustmentField.PRICE,
                ProposalAdjustmentSuggestionDTO.ofPrice(new BigDecimal("300.00"))));
  }

  @Test
  void theDriversListNamesWhatHoldsEachOpenProposalReadingTheCredentialsOncePerVan() {
    List<ServiceRequestModel> answered = new ArrayList<>();
    for (long id = 61L; id <= 63L; id++) {
      ServiceRequestModel request = storedRequest(ServiceRequestStatus.ANSWERED);
      request.setId(id);
      answered.add(request);
    }
    ServiceRequestModel converted = storedRequest(ServiceRequestStatus.CONVERTED);
    converted.setId(64L);
    List<ServiceRequestModel> all = new ArrayList<>(answered);
    all.add(converted);
    Pageable pageable = PageRequest.of(0, 20);
    when(requests.findPageByDriverIdAndStatusIn(
            20L, EnumSet.allOf(ServiceRequestStatus.class), pageable))
        .thenReturn(new PageImpl<>(all, pageable, 4));
    when(requests.findWithItemsByIdIn(anyCollection())).thenReturn(all);
    when(proposals.findCurrentByServiceRequestIdIn(anyCollection()))
        .thenReturn(
            List.of(
                new SummaryRow(71L, 61L, "a", 1, ProposalStatus.SENT, BigDecimal.TEN, 1),
                new SummaryRow(72L, 62L, "b", 1, ProposalStatus.SENT, BigDecimal.TEN, 1),
                new SummaryRow(73L, 63L, "c", 1, ProposalStatus.SENT, BigDecimal.TEN, 1),
                new SummaryRow(74L, 64L, "d", 1, ProposalStatus.ACCEPTED, BigDecimal.TEN, 1)));
    when(credentials.findCredentials(anyCollection(), any()))
        .thenReturn(Map.of(new DriverVehicleDTO(20L, 60L), recordRejected()));

    Page<ServiceRequestDriverResponseDTO> page =
        service.findPageForDriver(CARLOS_UID, null, null, pageable);

    verify(credentials).findCredentials(eq(Set.of(new DriverVehicleDTO(20L, 60L))), any());
    assertThat(page.getContent().subList(0, 3))
        .allSatisfy(
            response -> {
              assertThat(response.currentProposal().awaitingCredentials()).isTrue();
              assertThat(response.currentProposal().pendingCredentials())
                  .containsExactly(
                      new PendingCredentialResponseDTO(
                          CredentialRequirement.CRIMINAL_RECORD, false));
            });
    assertThat(page.getContent().getLast().currentProposal().awaitingCredentials()).isFalse();
    assertThat(page.getContent().getLast().currentProposal().pendingCredentials()).isEmpty();
  }

  @Test
  void theClientsListSaysTheAcceptWaitsWithoutNamingTheCredential() {
    ServiceRequestModel answered = storedRequest(ServiceRequestStatus.ANSWERED);
    Pageable pageable = PageRequest.of(0, 20);
    when(requests.findPageByClientIdAndStatusIn(
            10L, EnumSet.allOf(ServiceRequestStatus.class), pageable))
        .thenReturn(new PageImpl<>(List.of(answered), pageable, 1));
    when(requests.findWithItemsByIdIn(List.of(60L))).thenReturn(List.of(answered));
    when(proposals.findCurrentByServiceRequestIdIn(List.of(60L)))
        .thenReturn(
            List.of(new SummaryRow(70L, 60L, "a", 1, ProposalStatus.SENT, BigDecimal.TEN, 1)));
    when(credentials.findCredentials(anyCollection(), any()))
        .thenReturn(Map.of(new DriverVehicleDTO(20L, 60L), recordRejected()));

    ProposalSummaryResponseDTO current =
        service
            .findPageForClient(ANA_UID, null, null, null, pageable)
            .getContent()
            .getFirst()
            .currentProposal();

    assertThat(current.awaitingCredentials()).isTrue();
    assertThat(current.pendingCredentials()).isNull();
  }

  @Test
  void aListWithoutAnOpenProposalReadsNoCredentials() {
    ServiceRequestModel converted = storedRequest(ServiceRequestStatus.CONVERTED);
    Pageable pageable = PageRequest.of(0, 20);
    when(requests.findPageByDriverIdAndStatusIn(
            20L, EnumSet.allOf(ServiceRequestStatus.class), pageable))
        .thenReturn(new PageImpl<>(List.of(converted), pageable, 1));
    when(requests.findWithItemsByIdIn(List.of(60L))).thenReturn(List.of(converted));
    when(proposals.findCurrentByServiceRequestIdIn(List.of(60L)))
        .thenReturn(
            List.of(new SummaryRow(70L, 60L, "a", 1, ProposalStatus.ACCEPTED, BigDecimal.TEN, 1)));

    service.findPageForDriver(CARLOS_UID, null, null, pageable);

    verify(credentials).findCredentials(eq(Set.of()), any());
  }

  private static SchoolTransportCredentialsDTO recordRejected() {
    return new SchoolTransportCredentialsDTO(
        List.of(), EnumSet.of(CredentialRequirement.CRIMINAL_RECORD), Set.of());
  }

  @Test
  void theStatusFilterNarrowsTheListOfEachParty() {
    Pageable pageable = PageRequest.of(0, 20);
    when(requests.findPageByClientIdAndStatusIn(anyLong(), any(), eq(pageable)))
        .thenReturn(Page.empty(pageable));
    when(requests.findPageByDriverIdAndStatusIn(anyLong(), any(), eq(pageable)))
        .thenReturn(Page.empty(pageable));

    service.findPageForClient(ANA_UID, Set.of(ServiceRequestStatus.ANSWERED), null, null, pageable);
    service.findPageForDriver(
        CARLOS_UID,
        Set.of(ServiceRequestStatus.OPEN, ServiceRequestStatus.ANSWERED),
        null,
        pageable);

    verify(requests)
        .findPageByClientIdAndStatusIn(10L, Set.of(ServiceRequestStatus.ANSWERED), pageable);
    verify(requests)
        .findPageByDriverIdAndStatusIn(
            20L, Set.of(ServiceRequestStatus.OPEN, ServiceRequestStatus.ANSWERED), pageable);
    verify(requests, never()).findWithItemsByIdIn(any());
  }

  @Test
  void theAwaitingSignatureFilterNarrowsTheClientsOwnList() {
    Pageable pageable = PageRequest.of(0, 20);
    when(requests.findPageByClientIdAndStatusInAndAwaitingSignature(
            anyLong(), any(), anyBoolean(), eq(pageable)))
        .thenReturn(Page.empty(pageable));

    service.findPageForClient(
        ANA_UID, Set.of(ServiceRequestStatus.CONVERTED), true, null, pageable);
    service.findPageForClient(
        ANA_UID, Set.of(ServiceRequestStatus.CONVERTED), false, null, pageable);

    verify(requests)
        .findPageByClientIdAndStatusInAndAwaitingSignature(
            10L, Set.of(ServiceRequestStatus.CONVERTED), true, pageable);
    verify(requests)
        .findPageByClientIdAndStatusInAndAwaitingSignature(
            10L, Set.of(ServiceRequestStatus.CONVERTED), false, pageable);
    verify(requests, never()).findPageByClientIdAndStatusIn(any(), any(), any());
  }

  @Test
  void anEmptyStatusFilterListsEveryStatus() {
    Pageable pageable = PageRequest.of(0, 20);
    when(requests.findPageByClientIdAndStatusIn(anyLong(), any(), eq(pageable)))
        .thenReturn(Page.empty(pageable));

    service.findPageForClient(ANA_UID, Set.of(), null, null, pageable);

    verify(requests)
        .findPageByClientIdAndStatusIn(10L, EnumSet.allOf(ServiceRequestStatus.class), pageable);
  }

  @Test
  void aRequestWhosePairHasNoConversationReadsWithoutOne() {
    when(requests.findByTokenAndClientId("request", 10L))
        .thenReturn(Optional.of(storedRequest(ServiceRequestStatus.OPEN)));
    when(conversationService.findTokensOfPairs(Set.of(ANA_AND_CARLOS))).thenReturn(Map.of());

    assertThat(service.findForClient(ANA_UID, "request").conversationToken()).isNull();
  }

  @Test
  void anEmptyPageLooksUpNoConversation() {
    Pageable pageable = PageRequest.of(0, 20);
    when(requests.findPageByClientIdAndStatusIn(
            10L, EnumSet.allOf(ServiceRequestStatus.class), pageable))
        .thenReturn(Page.empty(pageable));

    assertThat(service.findPageForClient(ANA_UID, null, null, null, pageable)).isEmpty();
    verifyNoInteractions(conversationService);
  }

  @Test
  void theConversationFilterListsOnlyTheRequestsOfThatPairForEachParty() {
    Pageable pageable = PageRequest.of(0, 20);
    when(conversationService.findPairByToken("conversation"))
        .thenReturn(Optional.of(ANA_AND_CARLOS));
    when(requests.findPageByPairAndStatusIn(anyLong(), anyLong(), any(), eq(pageable)))
        .thenReturn(Page.empty(pageable));

    service.findPageForClient(ANA_UID, null, null, "conversation", pageable);
    service.findPageForDriver(
        CARLOS_UID, Set.of(ServiceRequestStatus.OPEN), "conversation", pageable);

    verify(requests)
        .findPageByPairAndStatusIn(10L, 20L, EnumSet.allOf(ServiceRequestStatus.class), pageable);
    verify(requests)
        .findPageByPairAndStatusIn(10L, 20L, Set.of(ServiceRequestStatus.OPEN), pageable);
    verify(requests, never()).findPageByClientIdAndStatusIn(any(), any(), any());
    verify(requests, never()).findPageByDriverIdAndStatusIn(any(), any(), any());
  }

  @Test
  void theConversationOfAnotherPairListsNothing() {
    Pageable pageable = PageRequest.of(0, 20);
    when(conversationService.findPairByToken("bruno-and-carlos"))
        .thenReturn(Optional.of(new ConversationService.Pair(11L, 20L)));
    when(conversationService.findPairByToken("ana-and-helena"))
        .thenReturn(Optional.of(new ConversationService.Pair(10L, 21L)));

    assertThat(service.findPageForClient(ANA_UID, null, null, "bruno-and-carlos", pageable))
        .isEmpty();
    assertThat(service.findPageForDriver(CARLOS_UID, null, "ana-and-helena", pageable)).isEmpty();
    verify(requests, never()).findPageByPairAndStatusIn(any(), any(), any(), any());
  }

  @Test
  void anUnknownConversationListsNothing() {
    Pageable pageable = PageRequest.of(0, 20);
    when(conversationService.findPairByToken("unknown")).thenReturn(Optional.empty());

    Page<ServiceRequestClientResponseDTO> page =
        service.findPageForClient(ANA_UID, null, null, "unknown", pageable);

    assertThat(page).isEmpty();
    assertThat(page.getTotalElements()).isZero();
    verify(requests, never()).findPageByPairAndStatusIn(any(), any(), any(), any());
  }

  @Test
  void withdrawingAnAnsweredRequestDeclinesItsSentProposal() {
    ServiceRequestModel answered = storedRequest(ServiceRequestStatus.ANSWERED);
    when(requests.findByTokenAndClientId("request", 10L)).thenReturn(Optional.of(answered));
    when(requests.updateStatus(
            60L, Set.of(ServiceRequestStatus.ANSWERED), ServiceRequestStatus.WITHDRAWN))
        .thenReturn(1);
    ProposalModel sent = new ProposalModel();
    sent.setId(70L);
    when(proposals.findByClientDriverIdAndStatus(40L, ProposalStatus.SENT))
        .thenReturn(Optional.of(sent));

    service.withdraw(ANA_UID, "request");

    verify(proposals).updateStatus(70L, ProposalStatus.SENT, ProposalStatus.DECLINED);
  }

  @Test
  void withdrawingAnOpenRequestTouchesNoProposal() {
    ServiceRequestModel open = storedRequest(ServiceRequestStatus.OPEN);
    when(requests.findByTokenAndClientId("request", 10L)).thenReturn(Optional.of(open));
    when(requests.updateStatus(
            60L, Set.of(ServiceRequestStatus.OPEN), ServiceRequestStatus.WITHDRAWN))
        .thenReturn(1);

    service.withdraw(ANA_UID, "request");

    verifyNoInteractions(proposals);
  }

  @Test
  void decliningAnAnsweredRequestWithdrawsItsSentProposalAndKeepsTheReason() {
    ServiceRequestModel answered = storedRequest(ServiceRequestStatus.ANSWERED);
    when(requests.findByTokenAndDriverId("request", 20L)).thenReturn(Optional.of(answered));
    when(requests.updateStatusWithDeclineReason(
            60L,
            Set.of(ServiceRequestStatus.ANSWERED),
            ServiceRequestStatus.DECLINED,
            ServiceRequestDeclineReason.NO_SEATS,
            "Só à tarde"))
        .thenReturn(1);
    ProposalModel sent = new ProposalModel();
    sent.setId(70L);
    when(proposals.findByClientDriverIdAndStatus(40L, ProposalStatus.SENT))
        .thenReturn(Optional.of(sent));

    service.decline(
        CARLOS_UID,
        "request",
        new ServiceRequestDeclineRequestDTO(ServiceRequestDeclineReason.NO_SEATS, "  Só à tarde "));

    verify(proposals).updateStatus(70L, ProposalStatus.SENT, ProposalStatus.WITHDRAWN);
  }

  @Test
  void aDeclineWithoutAMessageStoresNone() {
    ServiceRequestModel open = storedRequest(ServiceRequestStatus.OPEN);
    when(requests.findByTokenAndDriverId("request", 20L)).thenReturn(Optional.of(open));
    when(requests.updateStatusWithDeclineReason(any(), any(), any(), any(), any())).thenReturn(1);

    service.decline(CARLOS_UID, "request", declineWith(null));
    service.decline(CARLOS_UID, "request", declineWith("   "));

    verify(requests, times(2))
        .updateStatusWithDeclineReason(
            60L,
            Set.of(ServiceRequestStatus.OPEN),
            ServiceRequestStatus.DECLINED,
            ServiceRequestDeclineReason.OTHER,
            null);
  }

  @Test
  void aRequestThatIsNotOpenCannotBeWithdrawnNorDeclined() {
    for (ServiceRequestStatus terminal :
        EnumSet.complementOf(EnumSet.copyOf(ServiceRequestStatus.OPEN_STATUSES))) {
      ServiceRequestModel closed = storedRequest(terminal);
      when(requests.findByTokenAndClientId("request", 10L)).thenReturn(Optional.of(closed));
      when(requests.findByTokenAndDriverId("request", 20L)).thenReturn(Optional.of(closed));

      assertRefused(
          () -> service.withdraw(ANA_UID, "request"),
          HttpStatus.CONFLICT,
          "service_request.not_open");
      assertRefused(
          () -> service.decline(CARLOS_UID, "request", declineWith(null)),
          HttpStatus.CONFLICT,
          "service_request.not_open");
    }
    verify(requests, never()).updateStatus(any(), any(), any());
    verify(requests, never()).updateStatusWithDeclineReason(any(), any(), any(), any(), any());
  }

  @Test
  void anOpenRequestPastItsDeadlineIsNotOpenEvenBeforeTheSweep() {
    ServiceRequestModel overdue = storedRequest(ServiceRequestStatus.OPEN);
    overdue.setExpiresAt(Instant.now().minusSeconds(1));
    when(requests.findByTokenAndClientId("request", 10L)).thenReturn(Optional.of(overdue));

    assertRefused(
        () -> service.withdraw(ANA_UID, "request"),
        HttpStatus.CONFLICT,
        "service_request.not_open");
    verify(requests, never()).updateStatus(any(), any(), any());
  }

  @Test
  void losingTheConditionalWriteIsAConflictAndClosesNoProposal() {
    ServiceRequestModel answered = storedRequest(ServiceRequestStatus.ANSWERED);
    when(requests.findByTokenAndClientId("request", 10L)).thenReturn(Optional.of(answered));
    when(requests.updateStatus(any(), any(), any())).thenReturn(0);

    assertRefused(
        () -> service.withdraw(ANA_UID, "request"),
        HttpStatus.CONFLICT,
        "service_request.not_open");
    verifyNoInteractions(proposals);
  }

  @Test
  void closingThePairsNegotiationClosesTheOpenRequestAndItsSentProposal() {
    ServiceRequestModel answered = storedRequest(ServiceRequestStatus.ANSWERED);
    when(requests.findByClientDriverIdAndStatusIn(40L, ServiceRequestStatus.OPEN_STATUSES))
        .thenReturn(Optional.of(answered));
    when(requests.updateStatus(
            60L, ServiceRequestStatus.OPEN_STATUSES, ServiceRequestStatus.WITHDRAWN))
        .thenReturn(1);
    ProposalModel sent = new ProposalModel();
    sent.setId(90L);
    when(proposals.findByClientDriverIdAndStatus(40L, ProposalStatus.SENT))
        .thenReturn(Optional.of(sent));

    service.closeOpenRequestOf(link, ServiceRequestStatus.WITHDRAWN, ProposalStatus.DECLINED);

    verify(requests)
        .updateStatus(60L, ServiceRequestStatus.OPEN_STATUSES, ServiceRequestStatus.WITHDRAWN);
    verify(proposals).updateStatus(90L, ProposalStatus.SENT, ProposalStatus.DECLINED);
  }

  @Test
  void closingAPairWithoutAnOpenRequestChangesNothing() {
    service.closeOpenRequestOf(link, ServiceRequestStatus.DECLINED, ProposalStatus.WITHDRAWN);

    verify(requests, never()).updateStatus(any(), any(), any());
    verifyNoInteractions(proposals);
  }

  @Test
  void aRequestClosedMeanwhileLeavesTheProposalsAlone() {
    when(requests.findByClientDriverIdAndStatusIn(40L, ServiceRequestStatus.OPEN_STATUSES))
        .thenReturn(Optional.of(storedRequest(ServiceRequestStatus.OPEN)));
    when(requests.updateStatus(any(), any(), any())).thenReturn(0);

    service.closeOpenRequestOf(link, ServiceRequestStatus.DECLINED, ProposalStatus.WITHDRAWN);

    verifyNoInteractions(proposals);
  }

  @Test
  void expiresTheOverdueRequestsFoundUpToTheLimit() {
    Instant now = Instant.now();
    when(requests.findOverdueOpenIds(now, Limit.of(2))).thenReturn(List.of(60L, 61L));
    when(requests.expire(60L, now)).thenReturn(1);
    when(requests.expire(61L, now)).thenReturn(1);

    assertThat(service.expireOverdue(now, 2)).isEqualTo(2);
  }

  @Test
  void aRequestThatChangedBeforeItsWriteIsSkipped() {
    Instant now = Instant.now();
    when(requests.findOverdueOpenIds(now, Limit.of(200))).thenReturn(List.of(60L, 61L));
    when(requests.expire(60L, now)).thenReturn(0);
    when(requests.expire(61L, now)).thenReturn(1);

    assertThat(service.expireOverdue(now, 200)).isEqualTo(1);
    verify(requests).expire(61L, now);
  }

  @Test
  void aRequestThatFailsUnexpectedlyIsSkippedAndTheNextOneExpires() {
    Instant now = Instant.now();
    when(requests.findOverdueOpenIds(now, Limit.of(200))).thenReturn(List.of(60L, 61L));
    when(requests.expire(60L, now)).thenThrow(new DataIntegrityViolationException("broken row"));
    when(requests.expire(61L, now)).thenReturn(1);

    assertThat(service.expireOverdue(now, 200)).isEqualTo(1);
    verify(requests).expire(61L, now);
  }

  @Test
  void nothingOverdueExpiresNothing() {
    Instant now = Instant.now();
    when(requests.findOverdueOpenIds(now, Limit.of(200))).thenReturn(List.of());

    assertThat(service.expireOverdue(now, 200)).isZero();
    verify(requests, never()).expire(any(), any());
  }

  @Test
  void aSentRequestIsPublishedForTheDriver() {
    service.send(ANA_UID, request(item("lucas", mondayRoundTrip())));

    verify(events).publishEvent(new ServiceRequestEvent.Sent("request", CARLOS_UID));
  }

  @Test
  void aDeclinedRequestIsPublishedForTheClient() {
    when(requests.findByTokenAndDriverId("request", 20L))
        .thenReturn(Optional.of(storedRequest(ServiceRequestStatus.OPEN)));
    when(requests.updateStatusWithDeclineReason(any(), any(), any(), any(), any())).thenReturn(1);

    service.decline(CARLOS_UID, "request", declineWith(null));

    verify(events).publishEvent(new ServiceRequestEvent.Declined("request", ANA_UID));
  }

  @Test
  void aWithdrawnRequestIsPublishedForTheDriver() {
    when(requests.findByTokenAndClientId("request", 10L))
        .thenReturn(Optional.of(storedRequest(ServiceRequestStatus.OPEN)));
    when(requests.updateStatus(any(), any(), any())).thenReturn(1);

    service.withdraw(ANA_UID, "request");

    verify(events).publishEvent(new ServiceRequestEvent.Withdrawn("request", CARLOS_UID));
  }

  @Test
  void withdrawingForACompetingContractClosesTheSentProposalAndPublishesRetirementEvent() {
    ProposalModel sent = new ProposalModel();
    sent.setId(90L);
    when(requests.updateStatusWithWithdrawalReason(
            100L,
            ServiceRequestStatus.OPEN_STATUSES,
            ServiceRequestStatus.WITHDRAWN,
            ServiceRequestWithdrawalReason.CONTRACTED_ELSEWHERE))
        .thenReturn(1);
    when(proposals.findByClientDriverIdAndStatus(40L, ProposalStatus.SENT))
        .thenReturn(Optional.of(sent));

    assertThat(service.withdrawForCompetingContract(100L, "request", 40L, CARLOS_UID)).isTrue();

    verify(proposals).updateStatus(90L, ProposalStatus.SENT, ProposalStatus.DECLINED);
    verify(events)
        .publishEvent(new ServiceRequestEvent.RetiredForCompetingContract("request", CARLOS_UID));
  }

  @Test
  void withdrawingAnOpenRequestForACompetingContractPublishesEventWithoutClosingAnyProposal() {
    when(requests.updateStatusWithWithdrawalReason(
            100L,
            ServiceRequestStatus.OPEN_STATUSES,
            ServiceRequestStatus.WITHDRAWN,
            ServiceRequestWithdrawalReason.CONTRACTED_ELSEWHERE))
        .thenReturn(1);
    when(proposals.findByClientDriverIdAndStatus(40L, ProposalStatus.SENT))
        .thenReturn(Optional.empty());

    assertThat(service.withdrawForCompetingContract(100L, "request", 40L, CARLOS_UID)).isTrue();

    verify(proposals, never()).updateStatus(any(), any(), any());
    verify(events)
        .publishEvent(new ServiceRequestEvent.RetiredForCompetingContract("request", CARLOS_UID));
  }

  @Test
  void withdrawingForACompetingContractIsIdempotentWhenAlreadyClosed() {
    when(requests.updateStatusWithWithdrawalReason(
            100L,
            ServiceRequestStatus.OPEN_STATUSES,
            ServiceRequestStatus.WITHDRAWN,
            ServiceRequestWithdrawalReason.CONTRACTED_ELSEWHERE))
        .thenReturn(0);

    assertThat(service.withdrawForCompetingContract(100L, "request", 40L, CARLOS_UID)).isFalse();

    verifyNoInteractions(proposals, events);
  }

  private void assertNothingWritten() {
    verify(linkService, never()).findOrCreateForRequest(any(), any());
    verifyNoInteractions(conversationService, events);
    verify(requests, never()).saveAndFlush(any());
  }

  private void assertRefused(Runnable call, HttpStatus status, String key) {
    assertThatThrownBy(() -> call.run())
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            e -> {
              assertThat(e.getStatusCode()).isEqualTo(status);
              assertThat(e.getCode()).isEqualTo(key);
            });
  }

  private ServiceRequestCreateRequestDTO request(ServiceRequestItemRequestDTO... items) {
    return new ServiceRequestCreateRequestDTO(
        "carlos", DESIRED_START, " Portão azul ", List.of(items));
  }

  private ServiceRequestItemRequestDTO item(
      String dependentToken, List<ServiceRequestDayRequestDTO> days) {
    return new ServiceRequestItemRequestDTO(dependentToken, days);
  }

  private List<ServiceRequestDayRequestDTO> roundTrip(List<DayOfWeek> weekdays) {
    return weekdays.stream().map(weekday -> day(weekday, true, true)).toList();
  }

  private List<ServiceRequestDayRequestDTO> mondayRoundTrip() {
    return roundTrip(List.of(DayOfWeek.MONDAY));
  }

  private ServiceRequestDayRequestDTO day(
      DayOfWeek weekday, boolean needsOutbound, boolean needsReturn) {
    return new ServiceRequestDayRequestDTO(weekday, needsOutbound, needsReturn);
  }

  private ServiceRequestModel storedRequest(ServiceRequestStatus status) {
    ServiceRequestDayModel day = new ServiceRequestDayModel();
    day.setWeekday(DayOfWeek.MONDAY);
    day.setSchoolShift(SchoolShift.MORNING);
    day.setNeedsOutbound(true);
    day.setNeedsReturn(true);
    ServiceRequestItemModel item = new ServiceRequestItemModel();
    item.setId(80L);
    item.setDependentId(21L);
    item.setSnapshot(
        new ServiceRequestItemModel.Snapshot(
            ServiceRequestItemModel.Snapshot.CURRENT_VERSION,
            new ServiceRequestItemModel.Snapshot.Dependent("Lucas Souza", LUCAS_BIRTH_DATE),
            new ServiceRequestItemModel.Snapshot.School("Escola Municipal"),
            new ServiceRequestItemModel.Snapshot.Pickup("Campinas", "SP", "Cambuí")));
    item.addDay(day);
    ServiceRequestModel request = new ServiceRequestModel();
    request.setId(60L);
    request.setToken("request");
    request.setClientDriver(link);
    request.setStatus(status);
    request.setDesiredStartDate(DESIRED_START);
    request.setExpiresAt(Instant.now().plus(Duration.ofHours(1)));
    request.addItem(item);
    return request;
  }

  @Test
  void driverViewsBatchFetchAndAttachSchoolAddresses() {
    ServiceRequestModel first = storedRequest(ServiceRequestStatus.OPEN);
    first.getItems().forEach(item -> item.setSchoolId(7L));
    ServiceRequestModel second = storedRequest(ServiceRequestStatus.DECLINED);
    second.setId(61L);
    second.setToken("request-2");
    second.getItems().forEach(item -> item.setSchoolId(8L));
    AddressResponseDTO schoolSevenAddress =
        new AddressResponseDTO(
            "addr-7",
            "13073000",
            "Avenida Brasil",
            "500",
            null,
            "Guanabara",
            "campinas",
            "Campinas",
            "SP",
            null,
            null,
            true,
            null);
    when(requests.findByTokenAndDriverId("request", 20L)).thenReturn(Optional.of(first));
    when(requests.findPageByDriverIdAndStatusIn(eq(20L), any(), any()))
        .thenReturn(new PageImpl<>(List.of(first, second)));
    when(requests.findWithItemsByIdIn(List.of(60L, 61L))).thenReturn(List.of(first, second));
    when(schoolService.findAddressesBySchoolIds(List.of(7L)))
        .thenReturn(Map.of(7L, schoolSevenAddress));
    when(schoolService.findAddressesBySchoolIds(List.of(7L, 8L)))
        .thenReturn(Map.of(7L, schoolSevenAddress));
    when(requests.updateStatusWithDeclineReason(
            eq(60L),
            eq(Set.of(ServiceRequestStatus.OPEN)),
            eq(ServiceRequestStatus.DECLINED),
            any(),
            any()))
        .thenReturn(1);

    ServiceRequestDriverResponseDTO detail = service.findForDriver(CARLOS_UID, "request");
    assertThat(detail.items().getFirst().schoolAddress()).isEqualTo(schoolSevenAddress);

    Page<ServiceRequestDriverResponseDTO> page =
        service.findPageForDriver(CARLOS_UID, null, null, PageRequest.of(0, 10));
    assertThat(page.getContent())
        .extracting(req -> req.items().getFirst().schoolAddress())
        .containsExactly(schoolSevenAddress, null);
    verify(schoolService).findAddressesBySchoolIds(List.of(7L, 8L));

    ServiceRequestDriverResponseDTO declined =
        service.decline(CARLOS_UID, "request", declineWith("Sem vaga"));
    assertThat(declined.items().getFirst().schoolAddress()).isEqualTo(schoolSevenAddress);
  }

  private ServiceRequestDeclineRequestDTO declineWith(String note) {
    return new ServiceRequestDeclineRequestDTO(ServiceRequestDeclineReason.OTHER, note);
  }

  private UserModel user(Long id, String name, UserType type) {
    UserModel user = new UserModel();
    user.setId(id);
    user.setName(name);
    user.setType(type);
    return user;
  }

  private DependentModel dependent(
      Long id, String token, String name, LocalDate birthDate, Long addressId) {
    DependentModel dependent = new DependentModel();
    dependent.setId(id);
    dependent.setToken(token);
    dependent.setClientId(10L);
    dependent.setName(name);
    dependent.setBirthDate(birthDate);
    dependent.setSchoolId(7L);
    dependent.setAddressId(addressId);
    return dependent;
  }

  private AddressModel address(Long id, String neighborhood) {
    StateModel state = new StateModel();
    state.setUf("SP");
    CityModel city = new CityModel();
    city.setId(30L);
    city.setName("Campinas");
    city.setState(state);
    AddressModel address = new AddressModel();
    address.setId(id);
    address.setCity(city);
    address.setStreet("Rua A");
    address.setNeighborhood(neighborhood);
    return address;
  }

  private List<DependentSchoolDayModel> grid(Long dependentId, SchoolShift... mondayOnwards) {
    List<DependentSchoolDayModel> days = new ArrayList<>();
    for (int index = 0; index < mondayOnwards.length; index++) {
      DependentSchoolDayModel day = new DependentSchoolDayModel();
      day.setDependentId(dependentId);
      day.setWeekday(DayOfWeek.MONDAY.plus(index));
      day.setSchoolShift(mondayOnwards[index]);
      days.add(day);
    }
    return days;
  }

  private record SummaryRow(
      Long id,
      Long serviceRequestId,
      String token,
      Integer version,
      ProposalStatus status,
      BigDecimal totalAmount,
      Integer installments)
      implements ProposalRepository.CurrentProposalRow {
    @Override
    public Long getDriverId() {
      return 20L;
    }

    @Override
    public Long getVehicleId() {
      return 60L;
    }

    @Override
    public Long getServiceRequestId() {
      return serviceRequestId;
    }

    @Override
    public String getToken() {
      return token;
    }

    @Override
    public Integer getVersion() {
      return version;
    }

    @Override
    public ProposalStatus getStatus() {
      return status;
    }

    @Override
    public BigDecimal getTotalAmount() {
      return totalAmount;
    }

    @Override
    public Integer getInstallments() {
      return installments;
    }

    @Override
    public Instant getValidUntil() {
      return Instant.parse("2026-11-01T12:00:00Z");
    }

    @Override
    public LocalDate getStartsOn() {
      return LocalDate.of(2027, 2, 1);
    }

    @Override
    public Long getId() {
      return id;
    }

    @Override
    public Instant getKeptAt() {
      return null;
    }

    @Override
    public @Nullable String getContractToken() {
      return null;
    }

    @Override
    public @Nullable ContractStatus getContractStatus() {
      return null;
    }

    @Override
    public @Nullable ContractCancelReason getContractCancelReason() {
      return null;
    }
  }

  private record TokenRow(Long id, String token) implements DependentRepository.IdAndToken {
    @Override
    public Long getId() {
      return id;
    }

    @Override
    public String getToken() {
      return token;
    }
  }
}
