package br.com.vanep.proposal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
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
import br.com.vanep.address.service.AddressService;
import br.com.vanep.city.model.CityModel;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contract.dto.ContractGenerationRequestDTO;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contract.service.ContractGenerationService;
import br.com.vanep.contract.service.ContractTermsPolicy;
import br.com.vanep.deadlinereminder.enums.DeadlineKind;
import br.com.vanep.deadlinereminder.service.DeadlineReminderService;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.model.DependentSchoolDayModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.dependent.repository.DependentSchoolDayRepository;
import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.proposal.dto.PendingCredentialResponseDTO;
import br.com.vanep.proposal.dto.ProposalAcceptRequestDTO;
import br.com.vanep.proposal.dto.ProposalAdjustmentRequestDTO;
import br.com.vanep.proposal.dto.ProposalAdjustmentSuggestionDTO;
import br.com.vanep.proposal.dto.ProposalCreateRequestDTO;
import br.com.vanep.proposal.dto.ProposalDeclineRequestDTO;
import br.com.vanep.proposal.dto.ProposalItemRequestDTO;
import br.com.vanep.proposal.dto.ProposalResponseDTO;
import br.com.vanep.proposal.enums.ProposalAdjustmentField;
import br.com.vanep.proposal.enums.ProposalDeclineReason;
import br.com.vanep.proposal.enums.ProposalStatus;
import br.com.vanep.proposal.event.ProposalEvent;
import br.com.vanep.proposal.mapper.ProposalMapper;
import br.com.vanep.proposal.model.ProposalAdjustmentModel;
import br.com.vanep.proposal.model.ProposalItemModel;
import br.com.vanep.proposal.model.ProposalModel;
import br.com.vanep.proposal.repository.ProposalAdjustmentRepository;
import br.com.vanep.proposal.repository.ProposalRepository;
import br.com.vanep.schedule.dto.ScheduleSlotRequestDTO;
import br.com.vanep.schedule.mapper.ScheduleMapper;
import br.com.vanep.schedule.model.ScheduleModel;
import br.com.vanep.schedule.repository.ScheduleRepository;
import br.com.vanep.schedule.service.ScheduleService;
import br.com.vanep.schedule.service.ScheduleSlotPolicy;
import br.com.vanep.school.service.SchoolService;
import br.com.vanep.schooltransportcredential.dto.SchoolTransportCredentialsDTO;
import br.com.vanep.schooltransportcredential.enums.CredentialRequirement;
import br.com.vanep.schooltransportcredential.service.SchoolTransportCredentialService;
import br.com.vanep.servicerequest.enums.ServiceRequestStatus;
import br.com.vanep.servicerequest.model.ServiceRequestDayModel;
import br.com.vanep.servicerequest.model.ServiceRequestItemModel;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import br.com.vanep.servicerequest.repository.ServiceRequestRepository;
import br.com.vanep.servicerequest.service.ServiceRequestService;
import br.com.vanep.shared.enums.AdjustmentPolicy;
import br.com.vanep.shared.enums.CancellationPolicy;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.shared.enums.SchoolShift;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.shared.mapper.InstallmentMapper;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.service.UserService;
import br.com.vanep.vehicle.model.VehicleModel;
import br.com.vanep.vehicle.repository.VehicleRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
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
import org.springframework.http.HttpStatus;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProposalServiceTest {

  private static final ProposalAcceptRequestDTO CONSENT = new ProposalAcceptRequestDTO(true);

  private static final String ANA_UID = "ana-uid";
  private static final String CARLOS_UID = "carlos-uid";
  private static final ScheduleSlotRequestDTO MONDAY_OUTBOUND =
      new ScheduleSlotRequestDTO(
          DayOfWeek.MONDAY, RouteLeg.OUTBOUND, OperationShift.MORNING, LocalTime.of(6, 40));
  private static final ProposalAdjustmentSuggestionDTO PRICE_320 =
      ProposalAdjustmentSuggestionDTO.ofPrice(new BigDecimal("320.00"));
  private static final LocalDate STARTS_ON = LocalDate.now().plusMonths(1).withDayOfMonth(1);

  @Mock private ProposalRepository proposals;
  @Mock private ProposalAdjustmentRepository adjustments;
  @Mock private ServiceRequestRepository requests;
  @Mock private UserService users;
  @Mock private ClientRepository clients;
  @Mock private DriverRepository drivers;
  @Mock private DependentRepository dependents;
  @Mock private DependentSchoolDayRepository schoolDays;
  @Mock private AddressRepository addresses;
  @Mock private AddressService addressService;
  @Mock private SchoolService schoolService;
  @Mock private VehicleRepository vehicles;
  @Mock private ScheduleRepository scheduleRepository;
  @Mock private TransactionTemplate transactions;
  @Mock private ApplicationEventPublisher events;
  @Mock private DeadlineReminderService deadlineReminders;
  @Mock private SchoolTransportCredentialService credentials;
  @Mock private ContractGenerationService contractGeneration;
  @Mock private ContractRepository contracts;
  @Mock private ClientDriverRepository links;

  @Captor private ArgumentCaptor<ProposalModel> savedProposal;
  @Captor private ArgumentCaptor<ProposalAdjustmentModel> savedAdjustment;

  private ProposalService service;
  private ClientDriverModel link;
  private DriverModel carlos;
  private ServiceRequestModel request;
  private DependentModel lucas;
  private DependentModel marina;
  private AddressModel lucasHome;
  private List<DependentSchoolDayModel> grids;
  private VehicleModel van;
  private ProposalModel sent;

  private Instant now;

  @BeforeEach
  void setUp() {
    now = Instant.now();
    service =
        new ProposalService(
            proposals,
            adjustments,
            requests,
            users,
            clients,
            drivers,
            dependents,
            schoolDays,
            addresses,
            addressService,
            schoolService,
            vehicles,
            credentials,
            contractGeneration,
            contracts,
            links,
            new ScheduleService(scheduleRepository, new ScheduleSlotPolicy()),
            new ContractTermsPolicy(),
            new ProposalAcceptancePolicy(),
            new ProposalSlotsPolicy(),
            new ProposalAdjustmentPolicy(),
            new ProposalMapper(new ScheduleMapper(), new InstallmentMapper()),
            transactions,
            events,
            deadlineReminders,
            Clock.fixed(now, ZoneOffset.UTC));
    ContractModel generated = new ContractModel();
    generated.setId(900L);
    generated.setToken("generated-contract");
    when(contractGeneration.generate(any())).thenReturn(generated);
    when(proposals.recordResultingContract(anyLong(), anyLong())).thenReturn(1);
    when(schoolService.findAddressesBySchoolIds(any())).thenReturn(Map.of());
    when(addressService.toResponsesByIds(any())).thenReturn(Map.of());
    when(dependents.findAddressIdsByIdIn(any())).thenReturn(List.of());
    when(credentials.findCredentials(any(), any(), any()))
        .thenReturn(new SchoolTransportCredentialsDTO(List.of(), Set.of(), Set.of()));
    doAnswer(
            call -> {
              call.<Consumer<TransactionStatus>>getArgument(0).accept(null);
              return null;
            })
        .when(transactions)
        .executeWithoutResult(any());

    UserModel anaUser = user(1L, "Ana Souza", UserType.CLIENT);
    anaUser.setToken(ANA_UID);
    anaUser.setAddressId(82L);
    ClientModel ana = new ClientModel();
    ana.setId(10L);
    ana.setUser(anaUser);
    when(users.requireByTokenAndType(ANA_UID, UserType.CLIENT)).thenReturn(anaUser);
    when(clients.findByUserId(1L)).thenReturn(Optional.of(ana));

    UserModel carlosUser = user(2L, "Carlos Pereira", UserType.DRIVER);
    carlosUser.setToken(CARLOS_UID);
    carlosUser.setAddressId(81L);
    carlos = new DriverModel();
    carlos.setId(20L);
    carlos.setUser(carlosUser);
    carlos.setDisplayName(carlos.getUser().getName());
    carlos.setApprovalStatus(DriverApprovalStatus.APPROVED);
    when(users.requireByTokenAndType(CARLOS_UID, UserType.DRIVER)).thenReturn(carlosUser);
    when(drivers.findByUserId(2L)).thenReturn(Optional.of(carlos));

    link = new ClientDriverModel();
    link.setId(40L);
    link.setToken("link");
    link.setClient(ana);
    link.setDriver(carlos);

    request = new ServiceRequestModel();
    request.setId(50L);
    request.setToken("request");
    request.setClientDriver(link);
    request.setStatus(ServiceRequestStatus.OPEN);
    request.setExpiresAt(Instant.now().plus(Duration.ofHours(72)));
    request.addItem(
        requestItem(101L, 21L, "Lucas Souza", "Cambuí", SchoolShift.MORNING, SchoolShift.FULLTIME));
    request.addItem(requestItem(102L, 22L, "Marina Souza", null, SchoolShift.MORNING));
    when(requests.findByTokenAndDriverId("request", 20L)).thenReturn(Optional.of(request));
    when(requests.findByTokenAndClientId("request", 10L)).thenReturn(Optional.of(request));
    when(requests.findWithItemsByIdIn(List.of(50L))).thenReturn(List.of(request));
    when(requests.answer(eq(50L), any())).thenReturn(1);

    lucas = dependent(21L, "Lucas Souza", 31L);
    marina = dependent(22L, "Marina Souza", 32L);
    when(dependents.findTokensByIdIn(any()))
        .thenReturn(List.of(new IdAndToken(21L, "lucas"), new IdAndToken(22L, "marina")));
    when(dependents.findAllById(List.of(21L, 22L))).thenReturn(List.of(lucas, marina));
    when(dependents.lockByIdIn(List.of(21L, 22L))).thenReturn(List.of(lucas, marina));
    lucasHome = address(31L, "Cambuí");
    when(addresses.findAllById(any())).thenReturn(List.of(lucasHome, address(32L, null)));
    grids = new ArrayList<>();
    grids.add(gridDay(21L, DayOfWeek.MONDAY, SchoolShift.MORNING));
    grids.add(gridDay(21L, DayOfWeek.TUESDAY, SchoolShift.FULLTIME));
    grids.add(gridDay(22L, DayOfWeek.MONDAY, SchoolShift.MORNING));
    when(schoolDays.findByDependentIdIn(any())).thenReturn(grids);

    van = new VehicleModel();
    van.setId(60L);
    van.setToken("van");
    van.setDriver(carlos);
    van.setPlate("VAN1A23");
    van.setBrand("Renault");
    van.setModel("Master");
    van.setManufactureYear(2022);
    van.setColor("Branca");
    van.setCapacity(15);
    when(vehicles.findByToken("van")).thenReturn(Optional.of(van));
    when(vehicles.lockById(60L)).thenReturn(Optional.of(van));
    when(vehicles.findTokensByIdIn(List.of(60L)))
        .thenReturn(List.of(new VehicleIdAndToken(60L, "van")));

    when(proposals.findByClientDriverIdAndStatus(40L, ProposalStatus.SENT))
        .thenReturn(Optional.empty());
    when(proposals.findTopByServiceRequestIdOrderByVersionDesc(50L)).thenReturn(Optional.empty());
    when(scheduleRepository.save(any())).thenAnswer(call -> call.getArgument(0));
    when(proposals.saveAndFlush(any()))
        .thenAnswer(
            call -> {
              ProposalModel proposal = call.getArgument(0);
              proposal.setId(70L);
              proposal.setToken("proposal");
              long itemId = 700;
              for (ProposalItemModel item : proposal.getItems()) {
                item.setId(++itemId);
              }
              when(proposals.findByTokenAndDriverId("proposal", 20L))
                  .thenReturn(Optional.of(proposal));
              return proposal;
            });

    sent = sentProposal();
    when(proposals.findByTokenAndClientId("sent", 10L)).thenReturn(Optional.of(sent));
    when(proposals.findByTokenAndDriverId("sent", 20L)).thenReturn(Optional.of(sent));
    when(requests.updateStatus(eq(50L), eq(Set.of(ServiceRequestStatus.ANSWERED)), any()))
        .thenReturn(1);
    when(requests.reopen(eq(50L), any())).thenReturn(1);
    when(proposals.accept(eq(71L), any()))
        .thenAnswer(
            call -> {
              sent.setStatus(ProposalStatus.ACCEPTED);
              sent.setAcceptedAt(call.getArgument(1));
              return 1;
            });
    when(proposals.decline(eq(71L), any(), any()))
        .thenAnswer(
            call -> {
              sent.setStatus(ProposalStatus.DECLINED);
              sent.setDeclineReason(call.getArgument(1));
              sent.setDeclineNote(call.getArgument(2));
              return 1;
            });
    when(proposals.updateStatus(eq(71L), eq(ProposalStatus.SENT), any()))
        .thenAnswer(
            call -> {
              sent.setStatus(call.getArgument(2));
              return 1;
            });
    when(proposals.touchSent(71L)).thenReturn(1);
  }

  @Test
  void theFirstProposalIsVersionOneAndAnswersTheRequest() {
    Instant before = Instant.now();

    ProposalResponseDTO response = service.send(CARLOS_UID, "request", validBody());

    verify(requests).answer(eq(50L), any());
    verify(proposals, never()).updateStatus(anyLong(), any(), any());
    verify(proposals).saveAndFlush(savedProposal.capture());
    ProposalModel saved = savedProposal.getValue();
    assertThat(saved.getVersion()).isEqualTo(1);
    assertThat(saved.getParentProposalId()).isNull();
    assertThat(saved.getStatus()).isEqualTo(ProposalStatus.SENT);
    assertThat(saved.getClientDriver()).isSameAs(link);
    assertThat(saved.getVehicleId()).isEqualTo(60L);
    assertThat(saved.getMessage()).isEqualTo("Saio às 6h");
    assertThat(saved.getValidUntil())
        .isCloseTo(before.plus(Duration.ofDays(7)), within(5, ChronoUnit.SECONDS));
    assertThat(saved.getItems())
        .extracting(item -> item.getDependentId(), item -> item.getSchedule().getSlots().size())
        .containsExactlyInAnyOrder(tuple(21L, 2), tuple(22L, 2));
    assertThat(response.version()).isEqualTo(1);
    assertThat(response.status()).isEqualTo(ProposalStatus.SENT);
    assertThat(response.serviceRequestToken()).isEqualTo("request");
    assertThat(response.vehicle().plate()).isEqualTo("VAN1A23");
    verify(deadlineReminders).schedule(DeadlineKind.PROPOSAL, "proposal", saved.getValidUntil());
  }

  @Test
  void theValidityComesFromValidDays() {
    Instant before = Instant.now();

    service.send(CARLOS_UID, "request", bodyWithValidDays(2));

    verify(proposals).saveAndFlush(savedProposal.capture());
    assertThat(savedProposal.getValue().getValidUntil())
        .isCloseTo(before.plus(Duration.ofDays(2)), within(5, ChronoUnit.SECONDS));
  }

  @Test
  void aNewVersionSupersedesTheCurrentOneAndPointsToIt() {
    request.setStatus(ServiceRequestStatus.ANSWERED);
    ProposalModel first = existingProposal(80L, 1, ProposalStatus.SENT);
    when(proposals.findByClientDriverIdAndStatus(40L, ProposalStatus.SENT))
        .thenReturn(Optional.of(first));
    when(proposals.findTopByServiceRequestIdOrderByVersionDesc(50L)).thenReturn(Optional.of(first));
    when(proposals.updateStatus(80L, ProposalStatus.SENT, ProposalStatus.SUPERSEDED)).thenReturn(1);

    ProposalResponseDTO response = service.send(CARLOS_UID, "request", validBody());

    verify(proposals).updateStatus(80L, ProposalStatus.SENT, ProposalStatus.SUPERSEDED);
    verify(proposals).saveAndFlush(savedProposal.capture());
    assertThat(savedProposal.getValue().getVersion()).isEqualTo(2);
    assertThat(savedProposal.getValue().getParentProposalId()).isEqualTo(80L);
    assertThat(response.version()).isEqualTo(2);
  }

  @Test
  void aVersionAfterAWithdrawnOneHasItAsParentAndSupersedesNothing() {
    ProposalModel withdrawn = existingProposal(80L, 3, ProposalStatus.WITHDRAWN);
    when(proposals.findTopByServiceRequestIdOrderByVersionDesc(50L))
        .thenReturn(Optional.of(withdrawn));

    service.send(CARLOS_UID, "request", validBody());

    verify(proposals, never()).updateStatus(anyLong(), any(), any());
    verify(proposals).saveAndFlush(savedProposal.capture());
    assertThat(savedProposal.getValue().getVersion()).isEqualTo(4);
    assertThat(savedProposal.getValue().getParentProposalId()).isEqualTo(80L);
  }

  @Test
  void theDriverSeesTheDependentsByFirstNameOnly() {
    ProposalResponseDTO response = service.send(CARLOS_UID, "request", validBody());

    assertThat(response.items())
        .extracting(
            item -> item.dependentToken(),
            item -> item.dependentName(),
            item -> item.dependentFirstName())
        .containsExactly(tuple("lucas", null, "Lucas"), tuple("marina", null, "Marina"));
  }

  @Test
  void theDriverSeesTheVehicleOfTheCopyAfterEditingItAndTheClientDoesNotSeeIt() {
    van.setPlate("VAN9Z99");
    van.setColor("Prata");

    ProposalResponseDTO client = service.findForClient(ANA_UID, "sent");
    ProposalResponseDTO driver = service.findForDriver(CARLOS_UID, "sent");

    assertThat(client.vehicle()).isNull();
    assertThat(driver.vehicle().plate()).isEqualTo("VAN1A23");
    assertThat(driver.vehicle().color()).isEqualTo("Branca");
    assertThat(client.items())
        .extracting(item -> item.dependentName())
        .containsExactly("Lucas Souza", "Marina Souza");
  }

  @Test
  void theDriverSeesTheTokenOfTheOfferedVehicle() {
    assertThat(service.findForDriver(CARLOS_UID, "sent").vehicle().token()).isEqualTo("van");
  }

  @Test
  void theDriversChainReadsTheVehicleTokensInOneQuery() {
    ProposalModel first = existingProposal(80L, 1, ProposalStatus.SUPERSEDED);
    first.setVehicleId(61L);
    when(proposals.findChainByServiceRequestId(50L)).thenReturn(List.of(first, sent));
    when(vehicles.findTokensByIdIn(List.of(61L, 60L)))
        .thenReturn(
            List.of(new VehicleIdAndToken(61L, "old-van"), new VehicleIdAndToken(60L, "van")));

    assertThat(service.findChainForDriver(CARLOS_UID, "request"))
        .extracting(proposal -> proposal.vehicle().token())
        .containsExactly("old-van", "van");
    verify(vehicles, times(1)).findTokensByIdIn(any());
  }

  @Test
  void aCallerOfTheWrongTypeCannotSend() {
    when(users.requireByTokenAndType(ANA_UID, UserType.DRIVER))
        .thenThrow(ApiProblemException.forbidden("user.type.forbidden"));

    expectRefusal(
        () -> service.send(ANA_UID, "request", validBody()),
        HttpStatus.FORBIDDEN,
        "user.type.forbidden");
  }

  @Test
  void aRequestOfAnotherDriverIsNotFound() {
    expectRefusal(
        () -> service.send(CARLOS_UID, "other", validBody()),
        HttpStatus.NOT_FOUND,
        "service_request.not_found");
  }

  @Test
  void aClosedRequestTakesNoProposal() {
    for (ServiceRequestStatus closed :
        List.of(
            ServiceRequestStatus.CONVERTED,
            ServiceRequestStatus.DECLINED,
            ServiceRequestStatus.EXPIRED,
            ServiceRequestStatus.WITHDRAWN)) {
      request.setStatus(closed);

      expectRefusal(
          () -> service.send(CARLOS_UID, "request", validBody()),
          HttpStatus.CONFLICT,
          "proposal.request.not_open");
    }
  }

  @Test
  void anOverdueOpenRequestTakesNoProposalBeforeTheSweep() {
    request.setExpiresAt(Instant.now().minusSeconds(60));

    expectRefusal(
        () -> service.send(CARLOS_UID, "request", validBody()),
        HttpStatus.CONFLICT,
        "proposal.request.not_open");
  }

  @Test
  void aCredentialTheDriverStillHasToSendTakesNoProposal() {
    when(credentials.findCredentials(eq(carlos.getId()), eq(60L), any()))
        .thenReturn(
            new SchoolTransportCredentialsDTO(
                List.of(),
                EnumSet.of(
                    CredentialRequirement.VEHICLE_INSPECTION,
                    CredentialRequirement.CRIMINAL_RECORD,
                    CredentialRequirement.DRIVER_LICENSE),
                EnumSet.of(CredentialRequirement.VEHICLE_INSPECTION)));

    assertThatThrownBy(() -> service.send(CARLOS_UID, "request", validBody()))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            error -> {
              assertThat(error.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
              assertThat(error.getMessageKey()).isEqualTo("proposal.credentials.invalid");
              assertThat(error.getBody().getProperties())
                  .containsEntry("failedCredentials", List.of("DRIVER_LICENSE", "CRIMINAL_RECORD"));
            });
    verify(requests, never()).answer(anyLong(), any());
    verify(proposals, never()).saveAndFlush(any());
  }

  @Test
  void aCredentialAwaitingReviewLetsTheProposalGoAndShowsInTheDriversResponse() {
    when(credentials.findCredentials(any(), any(), any())).thenReturn(inspectionInReview());

    ProposalResponseDTO response = service.send(CARLOS_UID, "request", validBody());

    verify(proposals).saveAndFlush(any());
    assertThat(response.awaitingCredentials()).isTrue();
    assertThat(response.pendingCredentials())
        .containsExactly(
            new PendingCredentialResponseDTO(CredentialRequirement.VEHICLE_INSPECTION, true));
  }

  @Test
  void theClientLearnsOnlyThatTheAcceptWaitsForTheDriver() {
    when(credentials.findCredentials(any(), any(), any())).thenReturn(inspectionInReview());

    ProposalResponseDTO client = service.findForClient(ANA_UID, "sent");

    assertThat(client.awaitingCredentials()).isTrue();
    assertThat(client.pendingCredentials()).isNull();
  }

  @Test
  void aProposalWithValidCredentialsAwaitsNothing() {
    ProposalResponseDTO client = service.findForClient(ANA_UID, "sent");
    ProposalResponseDTO driver = service.findForDriver(CARLOS_UID, "sent");

    assertThat(client.awaitingCredentials()).isFalse();
    assertThat(driver.awaitingCredentials()).isFalse();
    assertThat(driver.pendingCredentials()).isEmpty();
  }

  @Test
  void aClosedProposalIsNotCheckedForCredentials() {
    sent.setStatus(ProposalStatus.DECLINED);
    clearInvocations(credentials);

    ProposalResponseDTO driver = service.findForDriver(CARLOS_UID, "sent");

    assertThat(driver.awaitingCredentials()).isFalse();
    assertThat(driver.pendingCredentials()).isEmpty();
    verifyNoInteractions(credentials);
  }

  @Test
  void aDriverWithoutPersonalAddressTakesNoProposal() {
    carlos.getUser().setAddressId(null);

    assertThatThrownBy(() -> service.send(CARLOS_UID, "request", validBody()))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            error -> {
              assertThat(error.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
              assertThat(error.getMessageKey()).isEqualTo("proposal.driver_address_required");
            });
    verify(requests, never()).answer(anyLong(), any());
    verify(proposals, never()).saveAndFlush(any());
  }

  @Test
  void theCredentialsAreCheckedForTheOfferedVanOnTheDayOfSending() {
    LocalDate today = SchoolTransportCredentialService.today();

    service.send(CARLOS_UID, "request", validBody());

    verify(credentials, atLeastOnce())
        .findCredentials(eq(carlos.getId()), eq(60L), argThat(day -> !day.isBefore(today)));
  }

  @Test
  void aRequestClosedWhileSendingTakesNoProposal() {
    when(requests.answer(eq(50L), any())).thenReturn(0);

    expectRefusal(
        () -> service.send(CARLOS_UID, "request", validBody()),
        HttpStatus.CONFLICT,
        "proposal.request.not_open");
  }

  @Test
  void anEndBeforeTheStartIsRefused() {
    expectRefusal(
        () -> service.send(CARLOS_UID, "request", bodyWithPeriod(STARTS_ON, STARTS_ON)),
        HttpStatus.UNPROCESSABLE_CONTENT,
        "proposal.period.invalid");
  }

  @Test
  void aPeriodLongerThanTwelveMonthsIsRefused() {
    expectRefusal(
        () ->
            service.send(
                CARLOS_UID,
                "request",
                bodyWithPeriod(STARTS_ON, STARTS_ON.plusMonths(12).plusDays(1))),
        HttpStatus.UNPROCESSABLE_CONTENT,
        "proposal.period.too_long");
  }

  @Test
  void aTotalBelowOneCentPerInstallmentIsRefused() {
    ProposalCreateRequestDTO valid = validBody();
    ProposalCreateRequestDTO body =
        new ProposalCreateRequestDTO(
            valid.startsOn(),
            valid.endsOn(),
            new BigDecimal("0.09"),
            10,
            valid.dueDay(),
            valid.enrollmentFee(),
            valid.adjustmentPolicy(),
            valid.cancellationPolicy(),
            valid.vehicleToken(),
            valid.validDays(),
            valid.message(),
            valid.items());

    expectRefusal(
        () -> service.send(CARLOS_UID, "request", body),
        HttpStatus.UNPROCESSABLE_CONTENT,
        "proposal.installments.below_one_cent");
  }

  @Test
  void itemsForOnlyOneOfTheTwoDependentsAreRefused() {
    expectRefusal(
        () -> service.send(CARLOS_UID, "request", bodyWithItems(item("lucas"))),
        HttpStatus.UNPROCESSABLE_CONTENT,
        "proposal.items.mismatch");
  }

  @Test
  void anItemForADependentOutsideTheRequestIsRefused() {
    expectRefusal(
        () ->
            service.send(
                CARLOS_UID, "request", bodyWithItems(item("lucas"), item("marina"), item("teo"))),
        HttpStatus.UNPROCESSABLE_CONTENT,
        "proposal.items.mismatch");
  }

  @Test
  void theSameDependentTwiceIsRefused() {
    expectRefusal(
        () -> service.send(CARLOS_UID, "request", bodyWithItems(item("lucas"), item("lucas"))),
        HttpStatus.UNPROCESSABLE_CONTENT,
        "proposal.items.mismatch");
  }

  @Test
  void aLegTheRequestDidNotAskForIsRefusedBeforeAnyWrite() {
    ProposalItemRequestDTO marinaOnTuesday =
        new ProposalItemRequestDTO("marina", List.of(slot(DayOfWeek.TUESDAY, RouteLeg.OUTBOUND)));

    expectRefusal(
        () -> service.send(CARLOS_UID, "request", bodyWithItems(item("lucas"), marinaOnTuesday)),
        HttpStatus.UNPROCESSABLE_CONTENT,
        "proposal.slots.not_requested");
    verify(requests, never()).answer(anyLong(), any());
  }

  @Test
  void fewerLegsThanRequestedAreSent() {
    ProposalItemRequestDTO lucasOnTuesdayMorning =
        new ProposalItemRequestDTO("lucas", List.of(slot(DayOfWeek.TUESDAY, RouteLeg.OUTBOUND)));

    ProposalResponseDTO response =
        service.send(CARLOS_UID, "request", bodyWithItems(lucasOnTuesdayMorning, item("marina")));

    assertThat(response.token()).isEqualTo("proposal");
  }

  @Test
  void aDependentRemovedSinceTheRequestIsRefused() {
    when(dependents.findAllById(List.of(21L, 22L))).thenReturn(List.of(lucas));

    expectRefusal(
        () -> service.send(CARLOS_UID, "request", validBody()),
        HttpStatus.UNPROCESSABLE_CONTENT,
        "proposal.item.dependent_unavailable");
  }

  @Test
  void anUnknownVehicleIsNotFound() {
    expectRefusal(
        () -> service.send(CARLOS_UID, "request", bodyWithVehicle("unknown")),
        HttpStatus.NOT_FOUND,
        "proposal.vehicle.not_found");
  }

  @Test
  void anInactiveVehicleIsNotFound() {
    van.setActive(false);

    expectRefusal(
        () -> service.send(CARLOS_UID, "request", validBody()),
        HttpStatus.NOT_FOUND,
        "proposal.vehicle.not_found");
  }

  @Test
  void aVehicleOfAnotherDriverIsNotFound() {
    DriverModel joana = new DriverModel();
    joana.setId(23L);
    van.setDriver(joana);

    expectRefusal(
        () -> service.send(CARLOS_UID, "request", validBody()),
        HttpStatus.NOT_FOUND,
        "proposal.vehicle.not_found");
  }

  @Test
  void aRepeatedWeekdayAndLegIsRefused() {
    ScheduleSlotRequestDTO monday = slot(DayOfWeek.MONDAY, RouteLeg.OUTBOUND);

    expectRefusal(
        () ->
            service.send(
                CARLOS_UID,
                "request",
                bodyWithItems(
                    new ProposalItemRequestDTO("lucas", List.of(monday, monday)), item("marina"))),
        HttpStatus.BAD_REQUEST,
        "schedule.slot.duplicate");
  }

  @Test
  void losingTheRaceOnTheSentIndexIsAConflict() {
    doThrow(new DataIntegrityViolationException("sent")).when(proposals).saveAndFlush(any());

    assertThatThrownBy(() -> service.send(CARLOS_UID, "request", validBody()))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            error -> {
              assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(error.getCode()).isEqualTo("proposal.sent_conflict");
            });
  }

  @Test
  void aVersionSupersededMeanwhileIsAConflict() {
    ProposalModel first = existingProposal(80L, 1, ProposalStatus.SENT);
    when(proposals.findByClientDriverIdAndStatus(40L, ProposalStatus.SENT))
        .thenReturn(Optional.of(first));
    when(proposals.updateStatus(80L, ProposalStatus.SENT, ProposalStatus.SUPERSEDED)).thenReturn(0);

    expectRefusal(
        () -> service.send(CARLOS_UID, "request", validBody()),
        HttpStatus.CONFLICT,
        "proposal.sent_conflict");
  }

  @Test
  void theChainComesOldestFirstWithTheAdjustmentsOfEachVersion() {
    ProposalModel first = existingProposal(80L, 1, ProposalStatus.SUPERSEDED);
    ProposalAdjustmentModel price = new ProposalAdjustmentModel();
    price.setProposalId(80L);
    price.setField(ProposalAdjustmentField.PRICE);
    price.setSuggestion(new ProposalAdjustmentModel.Suggestion.Price(new BigDecimal("320.00")));
    when(proposals.findChainByServiceRequestId(50L)).thenReturn(List.of(first, sent));
    when(adjustments.findByProposalIdInOrderByCreatedAtAscIdAsc(List.of(80L, 71L)))
        .thenReturn(List.of(price));

    List<ProposalResponseDTO> chain = service.findChainForClient(ANA_UID, "request");

    assertThat(chain).extracting(proposal -> proposal.version()).containsExactly(1, 2);
    assertThat(chain.getFirst().adjustments())
        .extracting(adjustment -> adjustment.suggestion())
        .containsExactly(PRICE_320);
    assertThat(chain.getLast().adjustments()).isEmpty();
    assertThat(service.findChainForDriver(CARLOS_UID, "request").getLast().items())
        .extracting(item -> item.dependentName())
        .containsOnlyNulls();
  }

  @Test
  void anotherClientsRequestHasNoChain() {
    expectRefusal(
        () -> service.findChainForClient(ANA_UID, "other"),
        HttpStatus.NOT_FOUND,
        "service_request.not_found");
  }

  @Test
  void anotherClientsProposalIsNotFound() {
    expectRefusal(
        () -> service.accept(ANA_UID, "other", CONSENT, false),
        HttpStatus.NOT_FOUND,
        "proposal.not_found");
  }

  @Test
  void aCallerOfTheWrongTypeIsRefusedBeforeTheConsentIsLookedAt() {
    when(users.requireByTokenAndType(CARLOS_UID, UserType.CLIENT))
        .thenThrow(ApiProblemException.forbidden("user.type.forbidden"));

    expectRefusal(
        () -> service.accept(CARLOS_UID, "sent", null, false),
        HttpStatus.FORBIDDEN,
        "user.type.forbidden");
  }

  @Test
  void acceptingWithoutABodyIsRefusedBeforeAnyWrite() {
    assertThatThrownBy(() -> service.accept(ANA_UID, "sent", null, false))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            error -> {
              assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
              assertThat(error.getMessageKey()).isEqualTo("proposal.accept.consent_required");
            });
    verify(proposals, never()).accept(anyLong(), any());
    verify(contractGeneration, never()).generate(any());
  }

  @Test
  void acceptingGeneratesTheContractFromTheProposalAndRecordsIt() {
    ArgumentCaptor<ContractGenerationRequestDTO> generation =
        ArgumentCaptor.forClass(ContractGenerationRequestDTO.class);

    ProposalResponseDTO response = service.accept(ANA_UID, "sent", CONSENT, false);

    verify(contractGeneration).generate(generation.capture());
    ContractGenerationRequestDTO requested = generation.getValue();
    assertThat(requested.clientDriverToken()).isEqualTo(link.getToken());
    assertThat(requested.totalAmount()).isEqualByComparingTo("6500.00");
    assertThat(requested.vehicleId()).isEqualTo(60L);
    assertThat(requested.vehicle().plate()).isEqualTo("VAN1A23");
    assertThat(requested.items()).extracting(item -> item.dependentId()).containsExactly(21L, 22L);
    assertThat(requested.proposal().token()).isEqualTo("sent");
    assertThat(requested.childDataConsentAt()).isEqualTo(requested.proposal().acceptedAt());
    verify(proposals).recordResultingContract(71L, 900L);
    assertThat(response.status()).isEqualTo(ProposalStatus.ACCEPTED);
  }

  @Test
  void theContractFollowsTheSigningDecidedBeforeTheAcceptance() {
    ArgumentCaptor<ContractGenerationRequestDTO> generation =
        ArgumentCaptor.forClass(ContractGenerationRequestDTO.class);

    service.accept(ANA_UID, "sent", CONSENT, true);

    verify(contractGeneration).generate(generation.capture());
    assertThat(generation.getValue().digitalSignature()).isTrue();
  }

  @Test
  void aConsentThatIsNotTrueIsRefusedEvenWithoutTheControllerValidation() {
    assertThatThrownBy(
            () -> service.accept(ANA_UID, "sent", new ProposalAcceptRequestDTO(false), false))
        .isInstanceOf(ApiProblemException.class);
    verify(contractGeneration, never()).generate(any());
  }

  @Test
  void aClientWithoutPersonalAddressAcceptsNothing() {
    link.getClient().getUser().setAddressId(null);

    assertThatThrownBy(() -> service.accept(ANA_UID, "sent", CONSENT, false))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            error -> {
              assertThat(error.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
              assertThat(error.getMessageKey())
                  .isEqualTo("proposal.accept.client_address_required");
            });
    verify(proposals, never()).accept(anyLong(), any());
    verify(contractGeneration, never()).generate(any());
  }

  @Test
  void theLinkIsLockedBeforeTheDependents() {
    service.accept(ANA_UID, "sent", CONSENT, false);

    InOrder order = inOrder(links, dependents);
    order.verify(links).lockByToken(link.getToken());
    order.verify(dependents).lockByIdIn(List.of(21L, 22L));
  }

  @Test
  void aSlotTakenMeanwhileLeavesTheContractUnrecorded() {
    when(contractGeneration.generate(any()))
        .thenThrow(ApiProblemException.conflict("proposal.accept.slot_taken"));

    assertThatThrownBy(() -> service.accept(ANA_UID, "sent", CONSENT, false))
        .isInstanceOf(ApiProblemException.class);
    verify(proposals, never()).recordResultingContract(anyLong(), anyLong());
    verifyNoInteractions(events);
  }

  @Test
  void theClientAcceptsAndTheRequestIsConverted() {
    ProposalResponseDTO response = service.accept(ANA_UID, "sent", CONSENT, false);

    verify(requests)
        .updateStatus(50L, Set.of(ServiceRequestStatus.ANSWERED), ServiceRequestStatus.CONVERTED);
    verify(proposals).accept(eq(71L), any());
    assertThat(response.status()).isEqualTo(ProposalStatus.ACCEPTED);
    assertThat(response.acceptedAt()).isNotNull();
  }

  @Test
  void theDependentsAndTheVehicleAreLockedBeforeTheAccept() {
    service.accept(ANA_UID, "sent", CONSENT, false);

    verify(dependents).lockByIdIn(List.of(21L, 22L));
    verify(vehicles).lockById(60L);
  }

  @Test
  void acceptingAfterTheValidityIsRefused() {
    sent.setValidUntil(Instant.now().minusSeconds(1));

    expectNothingAccepted(HttpStatus.CONFLICT, "proposal.expired");
  }

  @Test
  void acceptingAVersionThatIsNotCurrentIsRefused() {
    sent.setStatus(ProposalStatus.SUPERSEDED);

    expectNothingAccepted(HttpStatus.CONFLICT, "proposal.not_current");
  }

  @Test
  void acceptingARequestClosedMeanwhileIsRefused() {
    when(requests.updateStatus(eq(50L), eq(Set.of(ServiceRequestStatus.ANSWERED)), any()))
        .thenReturn(0);

    expectRefusal(
        () -> service.accept(ANA_UID, "sent", CONSENT, false),
        HttpStatus.CONFLICT,
        "proposal.not_current");
    verify(proposals, never()).accept(anyLong(), any());
  }

  @Test
  void acceptingAProposalReplacedMeanwhileIsRefused() {
    when(proposals.accept(eq(71L), any())).thenReturn(0);

    assertThatThrownBy(() -> service.accept(ANA_UID, "sent", CONSENT, false))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            error -> assertThat(error.getCode()).isEqualTo("proposal.not_current"));
  }

  @Test
  void acceptingAfterADependentWasRemovedIsStale() {
    when(dependents.lockByIdIn(List.of(21L, 22L))).thenReturn(List.of(lucas));

    expectNothingAccepted(HttpStatus.CONFLICT, "proposal.accept.stale");
  }

  @Test
  void acceptingAfterTheFamilyMovedIsStale() {
    lucasHome.setNeighborhood("Taquaral");

    expectNothingAccepted(HttpStatus.CONFLICT, "proposal.accept.stale");
  }

  @Test
  void acceptingAfterTheSchoolChangedIsStale() {
    lucas.setSchoolId(8L);

    expectNothingAccepted(HttpStatus.CONFLICT, "proposal.accept.stale");
  }

  @Test
  void acceptingAfterARequestedDayChangedPeriodIsStale() {
    grids.get(1).setSchoolShift(SchoolShift.MORNING);

    expectNothingAccepted(HttpStatus.CONFLICT, "proposal.accept.stale");
  }

  @Test
  void acceptingAfterTheDriverChangedThePlateIsStale() {
    van.setPlate("VAN9Z99");

    expectNothingAccepted(HttpStatus.CONFLICT, "proposal.accept.stale");
    assertThat(service.findForDriver(CARLOS_UID, "sent").vehicle().plate()).isEqualTo("VAN1A23");
  }

  @Test
  void acceptingAfterTheVehicleWasRemovedIsStale() {
    when(vehicles.lockById(60L)).thenReturn(Optional.empty());

    expectNothingAccepted(HttpStatus.CONFLICT, "proposal.accept.stale");
  }

  @Test
  void acceptingAfterTheDriverWasDeactivatedIsStale() {
    carlos.setActive(false);

    expectNothingAccepted(HttpStatus.CONFLICT, "proposal.accept.stale");
  }

  @Test
  void acceptingWhileACredentialIsPendingWaitsForTheDriver() {
    when(credentials.findCredentials(eq(carlos.getId()), eq(60L), any()))
        .thenReturn(
            new SchoolTransportCredentialsDTO(
                List.of(), EnumSet.of(CredentialRequirement.VEHICLE_INSPECTION), Set.of()));

    assertThatThrownBy(() -> service.accept(ANA_UID, "sent", CONSENT, false))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            error -> {
              assertThat(error.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
              assertThat(error.getMessageKey()).isEqualTo("proposal.accept.driver_pending");
            });
    verify(proposals, never()).accept(anyLong(), any());
    verify(requests, never()).updateStatus(anyLong(), any(), any());
  }

  @Test
  void aChangeInTheProposalOutranksThePendingCredential() {
    when(credentials.findCredentials(any(), any(), any())).thenReturn(inspectionInReview());
    van.setPlate("VAN9Z99");

    expectNothingAccepted(HttpStatus.CONFLICT, "proposal.accept.stale");
  }

  @Test
  void acceptingAfterTheDriverClearedTheirAddressIsStale() {
    carlos.getUser().setAddressId(null);

    expectNothingAccepted(HttpStatus.CONFLICT, "proposal.accept.stale");
  }

  @Test
  void acceptingAfterTheDriverWasRejectedIsStale() {
    carlos.setApprovalStatus(DriverApprovalStatus.REJECTED);

    expectNothingAccepted(HttpStatus.CONFLICT, "proposal.accept.stale");
  }

  @Test
  void aCorrectedNameOrBirthDateDoesNotBlockTheAccept() {
    lucas.setName("Lucas de Souza");
    lucas.setBirthDate(LocalDate.of(2016, 4, 3));

    assertThat(service.accept(ANA_UID, "sent", CONSENT, false).status())
        .isEqualTo(ProposalStatus.ACCEPTED);
  }

  @Test
  void theClientDeclinesAndTheRequestIsWithdrawn() {
    ProposalResponseDTO response = service.decline(ANA_UID, "sent", declineWith("  Caro demais  "));

    verify(requests)
        .updateStatus(50L, Set.of(ServiceRequestStatus.ANSWERED), ServiceRequestStatus.WITHDRAWN);
    verify(proposals).decline(71L, ProposalDeclineReason.PRICE_TOO_HIGH, "Caro demais");
    assertThat(response.status()).isEqualTo(ProposalStatus.DECLINED);
    assertThat(response.declineReason()).isEqualTo(ProposalDeclineReason.PRICE_TOO_HIGH);
    assertThat(response.declineNote()).isEqualTo("Caro demais");
  }

  @Test
  void declinesWithoutAMessage() {
    service.decline(ANA_UID, "sent", declineWith(null));

    verify(proposals).decline(71L, ProposalDeclineReason.PRICE_TOO_HIGH, null);
  }

  @Test
  void decliningAVersionThatIsNotCurrentIsRefused() {
    sent.setStatus(ProposalStatus.EXPIRED);

    expectRefusal(
        () -> service.decline(ANA_UID, "sent", declineWith(null)),
        HttpStatus.CONFLICT,
        "proposal.not_current");
    verify(requests, never()).updateStatus(anyLong(), any(), any());
    verify(proposals, never()).decline(anyLong(), any(), any());
  }

  @Test
  void theClientAsksToLowerThePrice() {
    ProposalAdjustmentModel stored = new ProposalAdjustmentModel();
    stored.setProposalId(71L);
    stored.setField(ProposalAdjustmentField.PRICE);
    stored.setSuggestion(new ProposalAdjustmentModel.Suggestion.Price(new BigDecimal("320.00")));
    when(adjustments.findByProposalIdInOrderByCreatedAtAscIdAsc(List.of(71L)))
        .thenReturn(List.of(stored));

    ProposalResponseDTO response =
        service.requestAdjustment(
            ANA_UID,
            "sent",
            new ProposalAdjustmentRequestDTO(ProposalAdjustmentField.PRICE, PRICE_320, "  "));

    verify(proposals).touchSent(71L);
    verify(adjustments).save(savedAdjustment.capture());
    assertThat(savedAdjustment.getValue().getProposalId()).isEqualTo(71L);
    assertThat(savedAdjustment.getValue().getSuggestion())
        .isEqualTo(new ProposalAdjustmentModel.Suggestion.Price(new BigDecimal("320.00")));
    assertThat(savedAdjustment.getValue().getNote()).isNull();
    assertThat(response.status()).isEqualTo(ProposalStatus.SENT);
    assertThat(response.adjustments())
        .extracting(adjustment -> adjustment.field(), adjustment -> adjustment.suggestion())
        .containsExactly(tuple(ProposalAdjustmentField.PRICE, PRICE_320));
  }

  @Test
  void anAdjustmentThatDoesNotFitItsFieldIsRefused() {
    expectAdjustmentRefused(
        ProposalAdjustmentField.OTHER, null, "proposal.adjustment.note.required");
    expectAdjustmentRefused(
        ProposalAdjustmentField.PRICE, null, "proposal.adjustment.suggestion.required");
    expectAdjustmentRefused(
        ProposalAdjustmentField.PERIOD, PRICE_320, "proposal.adjustment.suggestion.mismatch");
  }

  @Test
  void theClientSuggestsTheNewWeekOfOneStudentByToken() {
    service.requestAdjustment(
        ANA_UID,
        "sent",
        new ProposalAdjustmentRequestDTO(
            ProposalAdjustmentField.SCHEDULE, scheduleOf(MONDAY_OUTBOUND), null));

    verify(adjustments).save(savedAdjustment.capture());
    assertThat(savedAdjustment.getValue().getSuggestion())
        .isEqualTo(
            new ProposalAdjustmentModel.Suggestion.Schedule(
                List.of(
                    new ProposalAdjustmentModel.Suggestion.Student(
                        21L,
                        List.of(
                            new ProposalAdjustmentModel.Suggestion.Slot(
                                DayOfWeek.MONDAY,
                                RouteLeg.OUTBOUND,
                                OperationShift.MORNING,
                                LocalTime.of(6, 40)))))));
  }

  @Test
  void aScheduleTheDriverCouldNotOfferIsRefused() {
    ScheduleSlotRequestDTO sunday =
        new ScheduleSlotRequestDTO(
            DayOfWeek.SUNDAY, RouteLeg.OUTBOUND, OperationShift.MORNING, LocalTime.of(6, 40));
    ProposalItemRequestDTO lucasMonday =
        new ProposalItemRequestDTO("lucas", List.of(MONDAY_OUTBOUND));

    expectAdjustmentRefused(
        ProposalAdjustmentField.SCHEDULE,
        ProposalAdjustmentSuggestionDTO.ofSchedule(
            List.of(new ProposalItemRequestDTO("stranger", List.of(MONDAY_OUTBOUND)))),
        "proposal.adjustment.student.not_in_proposal");
    expectAdjustmentRefused(
        ProposalAdjustmentField.SCHEDULE,
        ProposalAdjustmentSuggestionDTO.ofSchedule(List.of(lucasMonday, lucasMonday)),
        "proposal.adjustment.student.repeated");
    expectAdjustmentRefused(
        ProposalAdjustmentField.SCHEDULE, scheduleOf(sunday), "proposal.slots.not_requested");
    expectRefusal(
        () ->
            service.requestAdjustment(
                ANA_UID,
                "sent",
                new ProposalAdjustmentRequestDTO(
                    ProposalAdjustmentField.SCHEDULE,
                    scheduleOf(MONDAY_OUTBOUND, MONDAY_OUTBOUND),
                    null)),
        HttpStatus.BAD_REQUEST,
        "schedule.slot.duplicate");
    verify(adjustments, never()).save(any());
  }

  @Test
  void aPeriodTheContractCouldNotHaveIsRefused() {
    expectAdjustmentRefused(
        ProposalAdjustmentField.PERIOD,
        ProposalAdjustmentSuggestionDTO.ofPeriod(STARTS_ON, STARTS_ON),
        "proposal.period.invalid");
    expectAdjustmentRefused(
        ProposalAdjustmentField.PERIOD,
        ProposalAdjustmentSuggestionDTO.ofPeriod(STARTS_ON, STARTS_ON.plusMonths(12).plusDays(1)),
        "proposal.period.too_long");
  }

  @Test
  void installmentsTheTotalCannotCoverAreRefused() {
    sent.setTotalAmount(new BigDecimal("0.05"));

    expectAdjustmentRefused(
        ProposalAdjustmentField.INSTALLMENTS,
        ProposalAdjustmentSuggestionDTO.ofInstallments(6),
        "proposal.installments.below_one_cent");
  }

  private ProposalAdjustmentSuggestionDTO scheduleOf(ScheduleSlotRequestDTO... slots) {
    return ProposalAdjustmentSuggestionDTO.ofSchedule(
        List.of(new ProposalItemRequestDTO("lucas", List.of(slots))));
  }

  private void expectAdjustmentRefused(
      ProposalAdjustmentField field, ProposalAdjustmentSuggestionDTO suggestion, String code) {
    expectRefusal(
        () ->
            service.requestAdjustment(
                ANA_UID, "sent", new ProposalAdjustmentRequestDTO(field, suggestion, null)),
        HttpStatus.UNPROCESSABLE_CONTENT,
        code);
    verify(adjustments, never()).save(any());
  }

  @Test
  void anotherClientsProposalIsNotFoundBeforeTheAdjustmentIsChecked() {
    expectRefusal(
        () ->
            service.requestAdjustment(
                ANA_UID,
                "other",
                new ProposalAdjustmentRequestDTO(ProposalAdjustmentField.OTHER, null, null)),
        HttpStatus.NOT_FOUND,
        "proposal.not_found");
  }

  @Test
  void aDriverIsForbiddenBeforeTheAdjustmentIsChecked() {
    when(users.requireByTokenAndType(CARLOS_UID, UserType.CLIENT))
        .thenThrow(ApiProblemException.forbidden("user.type.forbidden"));

    expectRefusal(
        () ->
            service.requestAdjustment(
                CARLOS_UID,
                "sent",
                new ProposalAdjustmentRequestDTO(ProposalAdjustmentField.OTHER, null, null)),
        HttpStatus.FORBIDDEN,
        "user.type.forbidden");
  }

  @Test
  void anAdjustmentOnAVersionReplacedMeanwhileIsRefused() {
    when(proposals.touchSent(71L)).thenReturn(0);

    expectRefusal(
        () ->
            service.requestAdjustment(
                ANA_UID,
                "sent",
                new ProposalAdjustmentRequestDTO(ProposalAdjustmentField.OTHER, null, "Só ida")),
        HttpStatus.CONFLICT,
        "proposal.not_current");
    verify(adjustments, never()).save(any());
  }

  @Test
  void theDriverWithdrawsAndTheRequestReopensWithANewDeadline() {
    Instant before = Instant.now();
    ArgumentCaptor<Instant> expiresAt = ArgumentCaptor.forClass(Instant.class);

    ProposalResponseDTO response = service.withdraw(CARLOS_UID, "sent");

    verify(requests).reopen(eq(50L), expiresAt.capture());
    assertThat(expiresAt.getValue())
        .isCloseTo(before.plus(Duration.ofHours(72)), within(5, ChronoUnit.SECONDS));
    verify(proposals).updateStatus(71L, ProposalStatus.SENT, ProposalStatus.WITHDRAWN);
    verify(deadlineReminders)
        .schedule(DeadlineKind.SERVICE_REQUEST, "request", expiresAt.getValue());
    assertThat(response.status()).isEqualTo(ProposalStatus.WITHDRAWN);
  }

  @Test
  void withdrawingAVersionThatIsNotCurrentIsRefused() {
    sent.setStatus(ProposalStatus.ACCEPTED);

    expectRefusal(
        () -> service.withdraw(CARLOS_UID, "sent"), HttpStatus.CONFLICT, "proposal.not_current");
    verify(requests, never()).reopen(anyLong(), any());
  }

  @Test
  void withdrawingWhenTheRequestClosedMeanwhileIsRefused() {
    when(requests.reopen(eq(50L), any())).thenReturn(0);

    expectRefusal(
        () -> service.withdraw(CARLOS_UID, "sent"), HttpStatus.CONFLICT, "proposal.not_current");
    verify(proposals, never()).updateStatus(anyLong(), any(), any());
  }

  @Test
  void theDriverKeepsTheTermsGivingTheFamilyAtLeastADayToAnswer() {
    when(adjustments.answerPending(eq(71L), any())).thenReturn(1);

    ProposalResponseDTO response = service.keepCurrent(CARLOS_UID, "sent");

    verify(proposals).touchSent(71L);
    verify(adjustments).answerPending(eq(71L), any());
    verify(events).publishEvent(new ProposalEvent.KeptCurrent("sent", ANA_UID));
    verify(proposals).extendValidUntil(71L, now.plus(Duration.ofHours(24)));
    verifyNoInteractions(deadlineReminders);
    assertThat(response.status()).isEqualTo(ProposalStatus.SENT);
  }

  @Test
  void keepingAfterTheValidityIsRefused() {
    sent.setValidUntil(now);

    expectRefusal(
        () -> service.keepCurrent(CARLOS_UID, "sent"), HttpStatus.CONFLICT, "proposal.expired");
    verify(adjustments, never()).answerPending(anyLong(), any());
    verify(proposals, never()).extendValidUntil(anyLong(), any());
  }

  @Test
  void askingForAnAdjustmentAfterTheValidityIsRefused() {
    sent.setValidUntil(now);

    expectRefusal(
        () ->
            service.requestAdjustment(
                ANA_UID,
                "sent",
                new ProposalAdjustmentRequestDTO(ProposalAdjustmentField.OTHER, null, "Só ida")),
        HttpStatus.CONFLICT,
        "proposal.expired");
    verify(adjustments, never()).save(any());
  }

  @Test
  void keepingWithoutAPendingAdjustmentIsRefused() {
    when(adjustments.answerPending(eq(71L), any())).thenReturn(0);

    expectRefusal(
        () -> service.keepCurrent(CARLOS_UID, "sent"),
        HttpStatus.CONFLICT,
        "proposal.adjustment.none_pending");
    verifyNoInteractions(events);
  }

  @Test
  void keepingAVersionThatIsNotCurrentIsRefused() {
    sent.setStatus(ProposalStatus.SUPERSEDED);

    expectRefusal(
        () -> service.keepCurrent(CARLOS_UID, "sent"), HttpStatus.CONFLICT, "proposal.not_current");
    verify(adjustments, never()).answerPending(anyLong(), any());
  }

  @Test
  void keepingAVersionReplacedMeanwhileIsRefused() {
    when(proposals.touchSent(71L)).thenReturn(0);

    expectRefusal(
        () -> service.keepCurrent(CARLOS_UID, "sent"), HttpStatus.CONFLICT, "proposal.not_current");
    verify(adjustments, never()).answerPending(anyLong(), any());
  }

  @Test
  void expiresTheOverdueProposalsAndReopensTheirRequests() {
    Instant now = Instant.now();
    when(proposals.findOverdueSentIds(now, Limit.of(200))).thenReturn(List.of(71L));
    when(proposals.findById(71L)).thenReturn(Optional.of(sent));

    int expired = service.expireOverdue(now, 200);

    assertThat(expired).isEqualTo(1);
    verify(requests).reopen(50L, now.plus(ServiceRequestService.ANSWER_WINDOW));
    verify(proposals).updateStatus(71L, ProposalStatus.SENT, ProposalStatus.EXPIRED);
    verify(deadlineReminders)
        .schedule(
            DeadlineKind.SERVICE_REQUEST, "request", now.plus(ServiceRequestService.ANSWER_WINDOW));
  }

  @Test
  void aProposalThatChangedBeforeItsWriteIsSkippedAndTheNextOneExpires() {
    Instant now = Instant.now();
    ProposalModel acceptedMeanwhile = existingProposal(80L, 1, ProposalStatus.SENT);
    when(proposals.findOverdueSentIds(now, Limit.of(2))).thenReturn(List.of(80L, 71L));
    when(proposals.findById(80L)).thenReturn(Optional.of(acceptedMeanwhile));
    when(proposals.findById(71L)).thenReturn(Optional.of(sent));
    when(proposals.updateStatus(80L, ProposalStatus.SENT, ProposalStatus.EXPIRED)).thenReturn(0);

    int expired = service.expireOverdue(now, 2);

    assertThat(expired).isEqualTo(1);
    verify(proposals).updateStatus(71L, ProposalStatus.SENT, ProposalStatus.EXPIRED);
  }

  @Test
  void aProposalThatFailsUnexpectedlyIsSkippedAndTheNextOneExpires() {
    Instant now = Instant.now();
    ProposalModel broken = existingProposal(80L, 1, ProposalStatus.SENT);
    when(proposals.findOverdueSentIds(now, Limit.of(2))).thenReturn(List.of(80L, 71L));
    when(proposals.findById(80L)).thenReturn(Optional.of(broken));
    when(proposals.findById(71L)).thenReturn(Optional.of(sent));
    when(proposals.updateStatus(80L, ProposalStatus.SENT, ProposalStatus.EXPIRED))
        .thenThrow(new DataIntegrityViolationException("broken row"));

    int expired = service.expireOverdue(now, 2);

    assertThat(expired).isEqualTo(1);
    verify(proposals).updateStatus(71L, ProposalStatus.SENT, ProposalStatus.EXPIRED);
  }

  @Test
  void nothingOverdueExpiresNothing() {
    Instant now = Instant.now();
    when(proposals.findOverdueSentIds(now, Limit.of(200))).thenReturn(List.of());

    assertThat(service.expireOverdue(now, 200)).isZero();
    verify(requests, never()).reopen(any(), any());
    verify(proposals, never()).updateStatus(anyLong(), any(), any());
  }

  @Test
  void aSentProposalIsPublishedForTheClient() {
    service.send(CARLOS_UID, "request", validBody());

    verify(events).publishEvent(new ProposalEvent.Sent("proposal", ANA_UID));
  }

  @Test
  void anAcceptedProposalIsPublishedForTheDriver() {
    service.accept(ANA_UID, "sent", CONSENT, false);

    verify(events)
        .publishEvent(new ProposalEvent.Accepted("sent", CARLOS_UID, "generated-contract"));
  }

  @Test
  void aDeclinedProposalIsPublishedForTheDriver() {
    service.decline(ANA_UID, "sent", declineWith(null));

    verify(events).publishEvent(new ProposalEvent.Declined("sent", CARLOS_UID));
  }

  @Test
  void anAdjustmentIsPublishedForTheDriver() {
    service.requestAdjustment(
        ANA_UID,
        "sent",
        new ProposalAdjustmentRequestDTO(ProposalAdjustmentField.PRICE, PRICE_320, null));

    verify(events)
        .publishEvent(
            new ProposalEvent.AdjustmentRequested(
                "sent", CARLOS_UID, ProposalAdjustmentField.PRICE));
  }

  @Test
  void aWithdrawalIsPublishedForTheFamily() {
    service.withdraw(CARLOS_UID, "sent");

    verify(events).publishEvent(new ProposalEvent.Withdrawn("sent", ANA_UID));
  }

  @Test
  void expirationsAndRefusalsAreNotPublished() {
    sent.setValidUntil(Instant.now().minusSeconds(60));
    expectRefusal(
        () -> service.accept(ANA_UID, "sent", CONSENT, false),
        HttpStatus.CONFLICT,
        "proposal.expired");
    when(proposals.findOverdueSentIds(any(), any())).thenReturn(List.of(71L));
    when(proposals.findById(71L)).thenReturn(Optional.of(sent));
    service.expireOverdue(Instant.now(), 10);

    verifyNoInteractions(events);
  }

  private static SchoolTransportCredentialsDTO inspectionInReview() {
    return new SchoolTransportCredentialsDTO(
        List.of(),
        EnumSet.of(CredentialRequirement.VEHICLE_INSPECTION),
        EnumSet.of(CredentialRequirement.VEHICLE_INSPECTION));
  }

  private void expectNothingAccepted(HttpStatus status, String key) {
    expectRefusal(() -> service.accept(ANA_UID, "sent", CONSENT, false), status, key);
    verify(proposals, never()).accept(anyLong(), any());
    verify(requests, never()).updateStatus(anyLong(), any(), any());
  }

  private void expectRefusal(Runnable call, HttpStatus status, String key) {
    assertThatThrownBy(call::run)
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            error -> {
              assertThat(error.getStatusCode()).isEqualTo(status);
              assertThat(error.getCode()).isEqualTo(key);
            });
    verify(proposals, never()).saveAndFlush(any());
    verify(adjustments, never()).save(any());
  }

  private ProposalCreateRequestDTO validBody() {
    return body(
        STARTS_ON, STARTS_ON.plusMonths(10), "van", null, List.of(item("lucas"), item("marina")));
  }

  private ProposalCreateRequestDTO bodyWithValidDays(int validDays) {
    return body(STARTS_ON, STARTS_ON.plusMonths(10), "van", validDays, validBody().items());
  }

  private ProposalCreateRequestDTO bodyWithPeriod(LocalDate startsOn, LocalDate endsOn) {
    return body(startsOn, endsOn, "van", null, validBody().items());
  }

  private ProposalCreateRequestDTO bodyWithVehicle(String vehicleToken) {
    return body(STARTS_ON, STARTS_ON.plusMonths(10), vehicleToken, null, validBody().items());
  }

  private ProposalCreateRequestDTO bodyWithItems(ProposalItemRequestDTO... items) {
    return body(STARTS_ON, STARTS_ON.plusMonths(10), "van", null, List.of(items));
  }

  private ProposalCreateRequestDTO body(
      LocalDate startsOn,
      LocalDate endsOn,
      String vehicleToken,
      Integer validDays,
      List<ProposalItemRequestDTO> items) {
    return new ProposalCreateRequestDTO(
        startsOn,
        endsOn,
        new BigDecimal("6500.00"),
        10,
        5,
        new BigDecimal("100.00"),
        AdjustmentPolicy.NONE,
        CancellationPolicy.NOTICE_30_DAYS,
        vehicleToken,
        validDays,
        "  Saio às 6h ",
        items);
  }

  private ProposalItemRequestDTO item(String dependentToken) {
    return new ProposalItemRequestDTO(
        dependentToken,
        List.of(
            slot(DayOfWeek.MONDAY, RouteLeg.OUTBOUND), slot(DayOfWeek.MONDAY, RouteLeg.RETURN)));
  }

  private ScheduleSlotRequestDTO slot(DayOfWeek weekday, RouteLeg leg) {
    return new ScheduleSlotRequestDTO(weekday, leg, OperationShift.MORNING, LocalTime.of(6, 40));
  }

  private ProposalModel sentProposal() {
    ProposalModel proposal = existingProposal(71L, 2, ProposalStatus.SENT);
    proposal.setToken("sent");
    proposal.addItem(proposalItem(711L, 21L));
    proposal.addItem(proposalItem(712L, 22L));
    return proposal;
  }

  private ProposalModel existingProposal(Long id, int version, ProposalStatus status) {
    ProposalModel proposal = new ProposalModel();
    proposal.setId(id);
    proposal.setToken("proposal-" + id);
    proposal.setClientDriver(link);
    proposal.setServiceRequest(request);
    proposal.setVersion(version);
    proposal.setStatus(status);
    proposal.setValidUntil(Instant.now().plus(Duration.ofDays(7)));
    proposal.setStartsOn(STARTS_ON);
    proposal.setEndsOn(STARTS_ON.plusMonths(10));
    proposal.setTotalAmount(new BigDecimal("6500.00"));
    proposal.setInstallments(10);
    proposal.setDueDay(5);
    proposal.setAdjustmentPolicy(AdjustmentPolicy.NONE);
    proposal.setCancellationPolicy(CancellationPolicy.NOTICE_30_DAYS);
    proposal.setVehicleId(60L);
    proposal.setSnapshot(
        new ProposalModel.Snapshot(
            ProposalModel.Snapshot.CURRENT_VERSION,
            new ProposalModel.Snapshot.Vehicle(
                "VAN1A23", "Renault", "Master", 2022, "Branca", 15)));
    return proposal;
  }

  private ProposalItemModel proposalItem(Long id, Long dependentId) {
    ProposalItemModel item = new ProposalItemModel();
    item.setId(id);
    item.setDependentId(dependentId);
    item.setSchedule(new ScheduleModel());
    return item;
  }

  private ServiceRequestItemModel requestItem(
      Long id, Long dependentId, String name, String neighborhood, SchoolShift... shifts) {
    ServiceRequestItemModel item = new ServiceRequestItemModel();
    item.setId(id);
    item.setDependentId(dependentId);
    item.setSchoolId(7L);
    item.setPickupCityId(5L);
    item.setSnapshot(
        new ServiceRequestItemModel.Snapshot(
            ServiceRequestItemModel.Snapshot.CURRENT_VERSION,
            new ServiceRequestItemModel.Snapshot.Dependent(name, LocalDate.of(2016, 4, 2)),
            new ServiceRequestItemModel.Snapshot.School("Escola Municipal"),
            new ServiceRequestItemModel.Snapshot.Pickup("Campinas", "SP", neighborhood)));
    for (int index = 0; index < shifts.length; index++) {
      ServiceRequestDayModel day = new ServiceRequestDayModel();
      day.setWeekday(DayOfWeek.of(index + 1));
      day.setSchoolShift(shifts[index]);
      day.setNeedsOutbound(true);
      day.setNeedsReturn(true);
      item.addDay(day);
    }
    return item;
  }

  private DependentModel dependent(Long id, String name, Long addressId) {
    DependentModel dependent = new DependentModel();
    dependent.setId(id);
    dependent.setName(name);
    dependent.setSchoolId(7L);
    dependent.setAddressId(addressId);
    return dependent;
  }

  private AddressModel address(Long id, String neighborhood) {
    CityModel campinas = new CityModel();
    campinas.setId(5L);
    AddressModel address = new AddressModel();
    address.setId(id);
    address.setCity(campinas);
    address.setNeighborhood(neighborhood);
    return address;
  }

  private DependentSchoolDayModel gridDay(Long dependentId, DayOfWeek weekday, SchoolShift shift) {
    DependentSchoolDayModel day = new DependentSchoolDayModel();
    day.setDependentId(dependentId);
    day.setWeekday(weekday);
    day.setSchoolShift(shift);
    return day;
  }

  private UserModel user(Long id, String name, UserType type) {
    UserModel user = new UserModel();
    user.setId(id);
    user.setName(name);
    user.setType(type);
    return user;
  }

  @Test
  void driverReadSkipsDependentPickupAddressLookupWhileClientReadLoadsItInBatch() {
    AddressResponseDTO schoolAddress =
        new AddressResponseDTO(
            "school-addr",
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
    AddressResponseDTO pickupAddress =
        new AddressResponseDTO(
            "pickup-addr",
            "13015904",
            "Rua das Flores",
            "10",
            null,
            "Cambuí",
            "campinas",
            "Campinas",
            "SP",
            null,
            null,
            true,
            null);
    when(schoolService.findAddressesBySchoolIds(List.of(7L))).thenReturn(Map.of(7L, schoolAddress));
    when(dependents.findAddressIdsByIdIn(List.of(21L, 22L)))
        .thenReturn(List.of(new DependentAddressRow(21L, 31L)));
    when(addressService.toResponsesByIds(List.of(31L))).thenReturn(Map.of(31L, pickupAddress));
    when(proposals.findByTokenAndDriverId("proposal", 20L)).thenReturn(Optional.of(sent));
    when(proposals.findByTokenAndClientId("proposal", 10L)).thenReturn(Optional.of(sent));

    ProposalResponseDTO driverView = service.findForDriver(CARLOS_UID, "proposal");

    assertThat(driverView.items().getFirst().schoolAddress()).isEqualTo(schoolAddress);
    assertThat(driverView.items().getFirst().pickupAddress()).isNull();
    verify(dependents, never()).findAddressIdsByIdIn(any());
    verify(addressService, never()).toResponsesByIds(any());

    ProposalResponseDTO clientView = service.findForClient(ANA_UID, "proposal");

    assertThat(clientView.items().getFirst().schoolAddress()).isEqualTo(schoolAddress);
    assertThat(clientView.items().getFirst().pickupAddress()).isEqualTo(pickupAddress);
    assertThat(clientView.items().getFirst().dependentAge()).isNull();
    verify(dependents).findAddressIdsByIdIn(List.of(21L, 22L));
    verify(addressService).toResponsesByIds(List.of(31L));
  }

  private record DependentAddressRow(Long getId, Long getAddressId)
      implements DependentRepository.IdAndAddressId {}

  private record IdAndToken(Long getId, String getToken)
      implements DependentRepository.IdAndToken {}

  private record VehicleIdAndToken(Long getId, String getToken)
      implements VehicleRepository.IdAndToken {}

  private ProposalDeclineRequestDTO declineWith(String note) {
    return new ProposalDeclineRequestDTO(ProposalDeclineReason.PRICE_TOO_HIGH, note);
  }
}
