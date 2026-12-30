package br.com.vanep.contract.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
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
import br.com.vanep.city.repository.CityRepository;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientdriver.enums.LinkOrigin;
import br.com.vanep.clientdriver.enums.RelationshipStatus;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.clientdriver.service.LinkStatusPolicy;
import br.com.vanep.competingnegotiation.handler.RetireCompetingNegotiationsJobHandler;
import br.com.vanep.contract.dto.ContractResponseDTO;
import br.com.vanep.contract.dto.ContractUpdateRequestDTO;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.enums.ContractViewer;
import br.com.vanep.contract.enums.SignatureOutcome;
import br.com.vanep.contract.mapper.ContractMapper;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractAdminFilter;
import br.com.vanep.contract.repository.ContractAdminQueryRepository;
import br.com.vanep.contract.repository.ContractItemRepository;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.mapper.ContractDocumentMapper;
import br.com.vanep.contractdocument.service.ContractDocumentService;
import br.com.vanep.contractdocument.service.SignatureDeadlinePolicy;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.service.JobService;
import br.com.vanep.schedule.dto.ScheduleSlotRequestDTO;
import br.com.vanep.schedule.mapper.ScheduleMapper;
import br.com.vanep.schedule.model.ScheduleModel;
import br.com.vanep.schedule.model.ScheduleSlotModel;
import br.com.vanep.schedule.repository.ScheduleRepository;
import br.com.vanep.schedule.service.ScheduleService;
import br.com.vanep.schedule.service.ScheduleSlotPolicy;
import br.com.vanep.school.model.SchoolModel;
import br.com.vanep.school.repository.SchoolRepository;
import br.com.vanep.school.service.SchoolService;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.shared.mapper.InstallmentMapper;
import br.com.vanep.state.model.StateModel;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.unlinkedpassenger.service.UnlinkedPassengerService;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.vehicle.repository.VehicleRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ContractServiceTest {

  private static final LocalDate STARTS_ON = LocalDate.of(2027, 2, 1);
  private static final LocalDate ENDS_ON = LocalDate.of(2027, 12, 15);
  private static final Clock CLOCK =
      Clock.fixed(
          STARTS_ON.atTime(12, 0).atZone(TripService.SERVICE_ZONE).toInstant(),
          TripService.SERVICE_ZONE);

  @Mock private ContractRepository contracts;
  @Mock private ContractAdminQueryRepository adminQueries;
  @Mock private ContractItemRepository items;
  @Mock private ClientDriverRepository links;
  @Mock private DependentRepository dependents;
  @Mock private SchoolRepository schools;
  @Mock private SchoolService schoolService;
  @Mock private CityRepository cities;
  @Mock private VehicleRepository vehicles;
  @Mock private AddressRepository addresses;
  @Mock private ScheduleRepository scheduleRepository;
  @Mock private UnlinkedPassengerService unlinkedPassengers;
  @Mock private ContractDocumentService documents;
  @Mock private JobService jobs;

  private ContractService service;
  private ClientDriverModel link;
  private DriverModel carlos;
  private SchoolModel school;
  private CityModel campinas;

  @BeforeEach
  void setUp() {
    when(contracts.save(any())).thenAnswer(call -> call.getArgument(0));
    when(contracts.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
    when(links.updateStatusUnlessBlocked(anyLong(), anyString())).thenReturn(1);
    when(scheduleRepository.save(any())).thenAnswer(call -> call.getArgument(0));
    when(contracts.findActiveByClientDriverId(anyLong())).thenReturn(Optional.empty());
    when(items.findSlotsByDependentIdAndContractStatusIn(anyLong(), any(), any(), any()))
        .thenReturn(List.of());
    when(items.findByContractIdIn(any())).thenReturn(List.of());
    when(schoolService.findAddressesBySchoolIds(any())).thenReturn(Map.of());

    ScheduleService scheduleService =
        new ScheduleService(scheduleRepository, new ScheduleSlotPolicy());
    service =
        new ContractService(
            contracts,
            items,
            links,
            dependents,
            schools,
            schoolService,
            cities,
            vehicles,
            addresses,
            scheduleService,
            new ContractTermsPolicy(),
            new ContractTransitionPolicy(),
            new LinkStatusPolicy(),
            new ContractMapper(
                new ScheduleMapper(),
                new InstallmentMapper(),
                new ContractDocumentMapper(new SignatureDeadlinePolicy(Duration.ofHours(48)))),
            unlinkedPassengers,
            documents,
            adminQueries,
            jobs,
            CLOCK);

    StateModel saoPaulo = new StateModel();
    saoPaulo.setUf("SP");
    campinas = new CityModel();
    campinas.setId(9L);
    campinas.setToken("campinas");
    campinas.setName("Campinas");
    campinas.setState(saoPaulo);
    school = new SchoolModel();
    school.setId(7L);
    school.setToken("school");
    school.setName("Escola Municipal");
    when(schools.findById(7L)).thenReturn(Optional.of(school));

    ClientModel maria = new ClientModel();
    maria.setId(1L);
    maria.setToken("maria");
    maria.setUser(user("Maria"));
    carlos = new DriverModel();
    carlos.setId(2L);
    carlos.setToken("carlos");
    carlos.setUser(user("Carlos"));
    carlos.setDisplayName(carlos.getUser().getName());
    carlos.setApprovalStatus(DriverApprovalStatus.APPROVED);
    link = new ClientDriverModel();
    link.setId(3L);
    link.setToken("link");
    link.setClient(maria);
    link.setDriver(carlos);
    link.setOrigin(LinkOrigin.CLIENT_SEARCH);
    link.setStatus(RelationshipStatus.PENDING);
    when(links.findByToken("link")).thenReturn(Optional.of(link));
    when(links.lockByToken("link")).thenReturn(Optional.of(link));

    registerDependent("lucas", 11L, 1L, 7L, address(21L, "Rua A", "10"));
    registerDependent("ana", 12L, 1L, 7L, address(22L, "Rua B", "20"));
  }

  @Test
  void buildingAnItemCopiesTheDependentsSchoolAddressAndSnapshot() {
    DependentModel lucas = dependents.findByToken("lucas").orElseThrow();
    lucas.setBirthDate(LocalDate.of(2018, 5, 10));

    ContractItemModel built = service.buildItem(link, lucas, List.of(outbound()));

    assertThat(built.getDependentId()).isEqualTo(11L);
    assertThat(built.getSchoolId()).isEqualTo(7L);
    assertThat(built.getPickupStreet()).isEqualTo("Rua A");
    assertThat(built.getPickupNumber()).isEqualTo("10");
    assertThat(built.getPickupCityId()).isEqualTo(9L);
    assertThat(built.getSnapshot()).isEqualTo(snapshot("lucas", "Escola Municipal", "Campinas"));
  }

  @Test
  void theContractIsReadFromTheSnapshotAndTheTokensById() {
    carlos.setWaitToleranceMinutes(10);
    ContractModel contract = contract(ContractStatus.ENDED);
    contract.setVehicleId(60L);
    ContractItemModel item = restoredItem(contract);
    item.setSnapshot(snapshot("Lucas Original", "Escola de Antes", "Campinas de Antes"));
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
    when(items.findByContractIdIn(List.of(30L))).thenReturn(List.of(item));
    when(dependents.findTokensByIdIn(List.of(11L)))
        .thenReturn(List.of(new DependentToken(11L, "lucas")));
    when(schools.findTokensByIdIn(List.of(7L))).thenReturn(List.of(new SchoolToken(7L, "school")));
    when(schoolService.findAddressesBySchoolIds(List.of(7L))).thenReturn(Map.of(7L, schoolAddress));
    when(cities.findTokensByIdIn(List.of(9L))).thenReturn(List.of(new CityToken(9L, "campinas")));
    when(vehicles.findTokensByIdIn(List.of(60L))).thenReturn(List.of(new VehicleToken(60L, "van")));

    ContractResponseDTO response = service.findByToken("contract", ContractViewer.ADMIN);

    assertThat(response.vehicleToken()).isEqualTo("van");
    assertThat(response.driverWaitToleranceMinutes()).isEqualTo(10);
    assertThat(response.items())
        .extracting(
            found -> found.dependentToken(),
            found -> found.dependentName(),
            found -> found.schoolToken(),
            found -> found.schoolName(),
            found -> found.schoolAddress(),
            found -> found.pickupCityToken(),
            found -> found.pickupCityName(),
            found -> found.pickupStateUf())
        .containsExactly(
            tuple(
                "lucas",
                "Lucas Original",
                "school",
                "Escola de Antes",
                schoolAddress,
                "campinas",
                "Campinas de Antes",
                "SP"));
    assertThat(response.items().getFirst().dependentAge()).isNotNull();
  }

  @Test
  void aContractWithoutAVanHasNoVehicleTokenAndLooksNoVanUp() {
    contract(ContractStatus.ACTIVE);

    ContractResponseDTO response = service.findByToken("contract", ContractViewer.ADMIN);

    assertThat(response.vehicleToken()).isNull();
    verify(vehicles, never()).findTokensByIdIn(any());
  }

  @Test
  void signingLocksTheDependentsBeforeCheckingTheirSlots() {
    ContractModel contract = contract(ContractStatus.AWAITING_SIGNATURES);
    ContractItemModel item = restoredItem(contract);
    when(items.findByContractIdIn(List.of(30L))).thenReturn(List.of(item));
    when(contracts.findStatusesByClientDriverId(3L)).thenReturn(List.of(ContractStatus.SIGNED));

    ContractResponseDTO response =
        service.update("contract", statusPatch(ContractStatus.SIGNED), ContractViewer.ADMIN);

    assertThat(response.status()).isEqualTo(ContractStatus.SIGNED);
    InOrder order = inOrder(dependents, items);
    order.verify(dependents).lockByIdIn(List.of(11L));
    order
        .verify(items)
        .findSlotsByDependentIdAndContractStatusIn(
            11L, ContractStatus.SIGNED_AND_NOT_ENDED, STARTS_ON, ENDS_ON);
  }

  @Test
  void signingIsRefusedWhenADependentAlreadyHasTheSlotInAnotherSignedContract() {
    ContractModel contract = contract(ContractStatus.AWAITING_SIGNATURES);
    when(items.findByContractIdIn(List.of(30L))).thenReturn(List.of(restoredItem(contract)));
    when(items.findSlotsByDependentIdAndContractStatusIn(
            11L, ContractStatus.SIGNED_AND_NOT_ENDED, STARTS_ON, ENDS_ON))
        .thenReturn(List.of(takenSlot(DayOfWeek.MONDAY, RouteLeg.OUTBOUND)));

    assertRefused(
        () -> service.update("contract", statusPatch(ContractStatus.SIGNED), ContractViewer.ADMIN),
        "409",
        "contract.item.slot_conflict");
    assertThat(contract.getStatus()).isEqualTo(ContractStatus.AWAITING_SIGNATURES);
    verify(contracts, never()).saveAndFlush(any());
  }

  @Test
  void signingWithAnotherLegOfTheSameDayIsAccepted() {
    ContractModel contract = contract(ContractStatus.AWAITING_SIGNATURES);
    when(items.findByContractIdIn(List.of(30L))).thenReturn(List.of(restoredItem(contract)));
    when(items.findSlotsByDependentIdAndContractStatusIn(
            11L, ContractStatus.SIGNED_AND_NOT_ENDED, STARTS_ON, ENDS_ON))
        .thenReturn(List.of(takenSlot(DayOfWeek.MONDAY, RouteLeg.RETURN)));
    when(contracts.findStatusesByClientDriverId(3L)).thenReturn(List.of(ContractStatus.SIGNED));

    assertThat(
            service
                .update("contract", statusPatch(ContractStatus.SIGNED), ContractViewer.ADMIN)
                .status())
        .isEqualTo(ContractStatus.SIGNED);
    verify(jobs)
        .enqueue(
            JobType.RETIRE_COMPETING_NEGOTIATIONS,
            new RetireCompetingNegotiationsJobHandler.Payload("contract"));
  }

  @Test
  void signingByPatchUsesTheContractsOwnTermWhenCheckingSlots() {
    ContractModel contract = contract(ContractStatus.AWAITING_SIGNATURES);
    LocalDate nextStart = LocalDate.of(2028, 2, 1);
    LocalDate nextEnd = LocalDate.of(2028, 12, 15);
    contract.setStartsOn(nextStart);
    contract.setEndsOn(nextEnd);
    when(items.findByContractIdIn(List.of(30L))).thenReturn(List.of(restoredItem(contract)));
    when(items.findSlotsByDependentIdAndContractStatusIn(
            11L, ContractStatus.SIGNED_AND_NOT_ENDED, STARTS_ON, ENDS_ON))
        .thenReturn(List.of(takenSlot(DayOfWeek.MONDAY, RouteLeg.OUTBOUND)));
    when(contracts.findStatusesByClientDriverId(3L)).thenReturn(List.of(ContractStatus.SIGNED));

    assertThat(
            service
                .update("contract", statusPatch(ContractStatus.SIGNED), ContractViewer.ADMIN)
                .status())
        .isEqualTo(ContractStatus.SIGNED);
    verify(items)
        .findSlotsByDependentIdAndContractStatusIn(
            11L, ContractStatus.SIGNED_AND_NOT_ENDED, nextStart, nextEnd);
  }

  @Test
  void markSignedBySignatureChecksSlotsWithinTheContractsOwnTerm() {
    ContractModel contract = contract(ContractStatus.AWAITING_SIGNATURES);
    LocalDate nextStart = LocalDate.of(2028, 2, 1);
    LocalDate nextEnd = LocalDate.of(2028, 12, 15);
    contract.setStartsOn(nextStart);
    contract.setEndsOn(nextEnd);
    when(items.findByContractIdIn(List.of(30L))).thenReturn(List.of(restoredItem(contract)));
    when(items.findSlotsByDependentIdAndContractStatusIn(
            11L, ContractStatus.SIGNED_AND_NOT_ENDED, STARTS_ON, ENDS_ON))
        .thenReturn(List.of(takenSlot(DayOfWeek.MONDAY, RouteLeg.OUTBOUND)));
    when(contracts.findStatusesByClientDriverId(3L)).thenReturn(List.of(ContractStatus.SIGNED));

    assertThat(service.markSignedBySignature(contract)).isEqualTo(SignatureOutcome.SIGNED);
    verify(items, times(2))
        .findSlotsByDependentIdAndContractStatusIn(
            11L, ContractStatus.SIGNED_AND_NOT_ENDED, nextStart, nextEnd);
    verify(jobs)
        .enqueue(
            JobType.RETIRE_COMPETING_NEGOTIATIONS,
            new RetireCompetingNegotiationsJobHandler.Payload("contract"));
  }

  @Test
  void markSignedBySignatureReturnsSlotTakenWhenAnOverlappingTermConflicts() {
    ContractModel contract = contract(ContractStatus.AWAITING_SIGNATURES);
    when(items.findByContractIdIn(List.of(30L))).thenReturn(List.of(restoredItem(contract)));
    when(items.findSlotsByDependentIdAndContractStatusIn(
            11L, ContractStatus.SIGNED_AND_NOT_ENDED, STARTS_ON, ENDS_ON))
        .thenReturn(List.of(takenSlot(DayOfWeek.MONDAY, RouteLeg.OUTBOUND)));

    assertThat(service.markSignedBySignature(contract)).isEqualTo(SignatureOutcome.SLOT_TAKEN);
    assertThat(contract.getStatus()).isEqualTo(ContractStatus.AWAITING_SIGNATURES);
  }

  @Test
  void cancellingAContractAwaitingSignaturesDoesNotCheckTheSlots() {
    contract(ContractStatus.AWAITING_SIGNATURES);
    when(contracts.findStatusesByClientDriverId(3L)).thenReturn(List.of(ContractStatus.CANCELLED));

    service.update("contract", statusPatch(ContractStatus.CANCELLED), ContractViewer.ADMIN);

    verify(dependents, never()).lockByIdIn(any());
    verify(items, never())
        .findSlotsByDependentIdAndContractStatusIn(anyLong(), any(), any(), any());
    verify(jobs, never()).enqueue(any(), any());
  }

  @Test
  void activatingAContractRetiresTheMergedPassengersOfItsDependents() {
    ContractModel contract = contract(ContractStatus.SIGNED);
    contract.setStartsOn(STARTS_ON.minusDays(1));
    contract.setEndsOn(STARTS_ON.plusMonths(6));
    ContractItemModel lucasItem = restoredItem(contract);
    ContractItemModel anaItem = restoredItem(contract);
    anaItem.setDependentId(12L);
    when(items.findByContractIdIn(List.of(30L))).thenReturn(List.of(lucasItem, anaItem));
    when(contracts.findStatusesByClientDriverId(3L)).thenReturn(List.of(ContractStatus.ACTIVE));

    service.update("contract", statusPatch(ContractStatus.ACTIVE), ContractViewer.ADMIN);

    verify(unlinkedPassengers)
        .retireMergedPassengers(
            eq(link.getDriver().getId()), argThat(dependentIds -> dependentIds.size() == 2));
  }

  @Test
  void activatingAContractBeforeItsStartDateIsRefusedAndChangesNothing() {
    ContractModel contract = contract(ContractStatus.SIGNED);
    contract.setStartsOn(STARTS_ON.plusDays(1));
    contract.setEndsOn(STARTS_ON.plusMonths(6));

    assertRefused(
        () -> service.update("contract", statusPatch(ContractStatus.ACTIVE), ContractViewer.ADMIN),
        "422",
        "contract.activation.before_start");
    assertThat(contract.getStatus()).isEqualTo(ContractStatus.SIGNED);
    verify(contracts, never()).saveAndFlush(any());
    verify(unlinkedPassengers, never()).retireMergedPassengers(anyLong(), any());
  }

  @Test
  void activatingUsesSaoPauloTimezoneWhenCheckingStartDate() {
    // 2027-02-01T01:00:00Z is still 2027-01-31 in America/Sao_Paulo.
    Clock utcNextDayClock = Clock.fixed(Instant.parse("2027-02-01T01:00:00Z"), ZoneOffset.UTC);
    ContractService saoPauloService =
        new ContractService(
            contracts,
            items,
            links,
            dependents,
            schools,
            schoolService,
            cities,
            vehicles,
            addresses,
            new ScheduleService(scheduleRepository, new ScheduleSlotPolicy()),
            new ContractTermsPolicy(),
            new ContractTransitionPolicy(),
            new LinkStatusPolicy(),
            new ContractMapper(
                new ScheduleMapper(),
                new InstallmentMapper(),
                new ContractDocumentMapper(new SignatureDeadlinePolicy(Duration.ofHours(48)))),
            unlinkedPassengers,
            documents,
            adminQueries,
            jobs,
            utcNextDayClock);
    ContractModel contract = contract(ContractStatus.SIGNED);
    contract.setStartsOn(LocalDate.of(2027, 2, 1));

    assertRefused(
        () ->
            saoPauloService.update(
                "contract", statusPatch(ContractStatus.ACTIVE), ContractViewer.ADMIN),
        "422",
        "contract.activation.before_start");
  }

  @Test
  void activatingAnAlreadyExpiredSignedContractDoesNotRetireMergedPassengers() {
    ContractModel contract = contract(ContractStatus.SIGNED);
    contract.setStartsOn(STARTS_ON.minusMonths(6));
    contract.setEndsOn(STARTS_ON.minusDays(1));
    when(items.findByContractIdIn(List.of(30L))).thenReturn(List.of(restoredItem(contract)));
    when(contracts.findStatusesByClientDriverId(3L)).thenReturn(List.of(ContractStatus.ACTIVE));

    service.update("contract", statusPatch(ContractStatus.ACTIVE), ContractViewer.ADMIN);

    verify(unlinkedPassengers, never()).retireMergedPassengers(anyLong(), any());
  }

  @Test
  void statusUpdateLocksTheLinkBeforeLoadingTheContract() {
    ContractModel contract = contract(ContractStatus.SUSPENDED);
    when(contracts.findClientDriverTokenByToken("contract")).thenReturn(Optional.of("link"));
    when(contracts.findStatusesByClientDriverId(3L)).thenReturn(List.of(ContractStatus.ACTIVE));

    service.update("contract", statusPatch(ContractStatus.ACTIVE), ContractViewer.ADMIN);

    assertThat(contract.getStatus()).isEqualTo(ContractStatus.ACTIVE);
    InOrder order = inOrder(contracts, links);
    order.verify(contracts).findClientDriverTokenByToken("contract");
    order.verify(links).lockByToken("link");
    order.verify(contracts).findByToken("contract");
  }

  @Test
  void aDependentOfAnotherClientIsRefused() {
    registerDependent("stranger", 13L, 99L, 7L, address(23L, "Rua C", "30"));
    DependentModel stranger = dependents.findByToken("stranger").orElseThrow();

    assertRefused(
        () -> service.buildItem(link, stranger, List.of(outbound())),
        "422",
        "contract.item.dependent_not_in_link");
  }

  @Test
  void aDependentWithoutSchoolIsRefused() {
    registerDependent("noschool", 14L, 1L, null, address(24L, "Rua D", "40"));
    DependentModel noSchool = dependents.findByToken("noschool").orElseThrow();

    assertRefused(
        () -> service.buildItem(link, noSchool, List.of(outbound())),
        "422",
        "contract.item.school_required");
  }

  @Test
  void aDependentWithoutAddressIsRefused() {
    registerDependent("noaddress", 15L, 1L, 7L, null);
    DependentModel noAddress = dependents.findByToken("noaddress").orElseThrow();

    assertRefused(
        () -> service.buildItem(link, noAddress, List.of(outbound())),
        "422",
        "contract.item.address_required");
  }

  @Test
  void aConcurrentActivationThatWinsTheActiveIndexIsAConflict() {
    contract(ContractStatus.SIGNED);
    when(contracts.saveAndFlush(any()))
        .thenThrow(new DataIntegrityViolationException("contract_client_driver_active_key"));

    assertRefused(
        () -> service.update("contract", statusPatch(ContractStatus.ACTIVE), ContractViewer.ADMIN),
        "409",
        "contract.active_conflict");
  }

  @Test
  void aDriverPendingApprovalCannotBeContracted() {
    carlos.setApprovalStatus(DriverApprovalStatus.PENDING);

    assertRefused(
        () -> service.ensureLinkCanBeContracted(link), "422", "contract.driver.not_approved");
  }

  @Test
  void aBlockedLinkCannotBeContracted() {
    link.setStatus(RelationshipStatus.BLOCKED);

    assertRefused(() -> service.ensureLinkCanBeContracted(link), "422", "contract.link.blocked");
  }

  @Test
  void anInvertedPeriodIsRefusedWithTheTermsPolicyKey() {
    assertRefused(
        () -> service.ensureValidTerms(ENDS_ON, STARTS_ON, new BigDecimal("4200.00"), 12),
        "422",
        "contract.period.invalid");
  }

  @Test
  void aPeriodLongerThanTwelveMonthsIsRefusedWithTheTermsPolicyKey() {
    assertRefused(
        () ->
            service.ensureValidTerms(
                STARTS_ON, STARTS_ON.plusMonths(12).plusDays(1), new BigDecimal("4200.00"), 12),
        "422",
        "contract.period.too_long");
  }

  @Test
  void aTotalBelowOneCentPerInstallmentIsRefusedWithTheTermsPolicyKey() {
    assertRefused(
        () -> service.ensureValidTerms(STARTS_ON, ENDS_ON, new BigDecimal("0.11"), 12),
        "422",
        "contract.installments.below_one_cent");
  }

  @Test
  void endingAnActiveContractDeactivatesTheLink() {
    ContractModel contract = contract(ContractStatus.ACTIVE);
    link.setStatus(RelationshipStatus.ACTIVE);
    when(contracts.findStatusesByClientDriverId(3L)).thenReturn(List.of(ContractStatus.ENDED));

    ContractResponseDTO response =
        service.update("contract", statusPatch(ContractStatus.ENDED), ContractViewer.ADMIN);

    assertThat(contract.getStatus()).isEqualTo(ContractStatus.ENDED);
    assertThat(response.status()).isEqualTo(ContractStatus.ENDED);
    verify(links).updateStatusUnlessBlocked(3L, "INACTIVE");
  }

  @Test
  void onlyAFinalStatusRecordsWhenTheContractClosed() {
    for (ContractStatus target :
        List.of(ContractStatus.SUSPENDED, ContractStatus.ENDED, ContractStatus.TERMINATED)) {
      ContractModel contract = contract(ContractStatus.ACTIVE);

      ContractResponseDTO response =
          service.update("contract", statusPatch(target), ContractViewer.ADMIN);

      Instant expected = target == ContractStatus.SUSPENDED ? null : CLOCK.instant();
      assertThat(contract.getClosedAt()).as("closedAt of %s", target).isEqualTo(expected);
      assertThat(response.closedAt()).isEqualTo(expected);
    }
  }

  @Test
  void aContractOfARemovedVanKeepsItsTokenWithoutTheVanDetails() {
    ContractModel contract = contract(ContractStatus.ACTIVE);
    contract.setVehicleId(44L);
    when(vehicles.findByIdIn(List.of(44L))).thenReturn(List.of());

    ContractResponseDTO response =
        service.update("contract", statusPatch(ContractStatus.ENDED), ContractViewer.ADMIN);

    assertThat(response.vehicle()).isNull();
  }

  @Test
  void suspendingAnActiveContractKeepsTheLinkActive() {
    contract(ContractStatus.ACTIVE);
    link.setStatus(RelationshipStatus.ACTIVE);
    when(contracts.findStatusesByClientDriverId(3L)).thenReturn(List.of(ContractStatus.SUSPENDED));

    service.update("contract", statusPatch(ContractStatus.SUSPENDED), ContractViewer.ADMIN);

    verify(links).updateStatusUnlessBlocked(3L, "ACTIVE");
  }

  @Test
  void reopeningAnEndedContractIsRefused() {
    ContractModel contract = contract(ContractStatus.ENDED);

    assertRefused(
        () -> service.update("contract", statusPatch(ContractStatus.ACTIVE), ContractViewer.ADMIN),
        "409",
        "contract.status.invalid_transition");
    assertThat(contract.getStatus()).isEqualTo(ContractStatus.ENDED);
  }

  @Test
  void supersedingByPatchIsRefused() {
    contract(ContractStatus.ACTIVE);

    assertRefused(
        () ->
            service.update(
                "contract", statusPatch(ContractStatus.SUPERSEDED), ContractViewer.ADMIN),
        "422",
        "contract.status.requires_successor");
  }

  @Test
  void aNullStatusIsRefused() {
    contract(ContractStatus.ACTIVE);

    assertRefused(
        () ->
            service.update(
                "contract",
                new ContractUpdateRequestDTO(JsonNullable.of(null)),
                ContractViewer.ADMIN),
        "400",
        "contract.status.required");
  }

  @Test
  void reactivatingASuspendedContractIsRefusedWhenTheLinkHasAnotherActiveOne() {
    contract(ContractStatus.SUSPENDED);
    ContractModel otherActive = contract(ContractStatus.ACTIVE, "other", 31L);
    when(contracts.findActiveByClientDriverId(3L)).thenReturn(Optional.of(otherActive));

    assertRefused(
        () -> service.update("contract", statusPatch(ContractStatus.ACTIVE), ContractViewer.ADMIN),
        "409",
        "contract.active_conflict");
  }

  @Test
  void aConcurrentReactivationThatWinsTheActiveIndexIsAConflict() {
    contract(ContractStatus.SUSPENDED);
    when(contracts.saveAndFlush(any()))
        .thenThrow(new DataIntegrityViolationException("contract_client_driver_active_key"));

    assertRefused(
        () -> service.update("contract", statusPatch(ContractStatus.ACTIVE), ContractViewer.ADMIN),
        "409",
        "contract.active_conflict");
  }

  @Test
  void anEmptyPatchChangesNothing() {
    ContractModel contract = contract(ContractStatus.ACTIVE);

    service.update("contract", new ContractUpdateRequestDTO(null), ContractViewer.ADMIN);

    assertThat(contract.getStatus()).isEqualTo(ContractStatus.ACTIVE);
    verify(contracts, never()).save(any());
    verify(links, never()).updateStatusUnlessBlocked(anyLong(), anyString());
  }

  @Test
  void deletingTheOnlyContractReturnsTheLinkToPending() {
    ContractModel contract = contract(ContractStatus.ACTIVE);
    link.setStatus(RelationshipStatus.ACTIVE);
    when(contracts.findStatusesByClientDriverId(3L)).thenReturn(List.of());

    service.delete("contract");

    verify(contracts).delete(contract);
    verify(links).updateStatusUnlessBlocked(3L, "PENDING");
  }

  @Test
  void restoringBringsBackTheItemsAndTheirSchedulesAndRecomputesTheLink() {
    when(contracts.existsDeletedByToken("contract")).thenReturn(true);
    when(contracts.existsActiveConflictForRestore("contract")).thenReturn(false);
    contract(ContractStatus.ACTIVE);
    when(contracts.findStatusesByClientDriverId(3L)).thenReturn(List.of(ContractStatus.ACTIVE));

    service.restore("contract", ContractViewer.ADMIN);

    verify(contracts).restoreByToken("contract");
    verify(items).restoreByContractToken("contract");
    verify(items).restoreSchedulesByContractToken("contract");
    verify(items).restoreSlotsByContractToken("contract");
    verify(links).updateStatusUnlessBlocked(3L, "ACTIVE");
    verify(jobs)
        .enqueue(
            JobType.RETIRE_COMPETING_NEGOTIATIONS,
            new RetireCompetingNegotiationsJobHandler.Payload("contract"));
  }

  @Test
  void restoringIsRefusedWhenAnItemCollidesWithAnotherSignedContractNotEnded() {
    when(contracts.existsDeletedByToken("contract")).thenReturn(true);
    ContractModel contract = contract(ContractStatus.SUSPENDED);
    ContractItemModel restored = restoredItem(contract);
    when(items.findByContractIdIn(List.of(30L))).thenReturn(List.of(restored));
    when(items.findSlotsByDependentIdAndContractStatusIn(
            11L, ContractStatus.SIGNED_AND_NOT_ENDED, STARTS_ON, ENDS_ON))
        .thenReturn(
            List.of(
                takenSlot(DayOfWeek.MONDAY, RouteLeg.OUTBOUND, 40L),
                takenSlot(DayOfWeek.MONDAY, RouteLeg.OUTBOUND, 50L)));

    assertRefused(
        () -> service.restore("contract", ContractViewer.ADMIN),
        "409",
        "contract.item.slot_conflict");
  }

  @Test
  void restoringASignedContractLocksItsDependentsBeforeCheckingTheSlots() {
    when(contracts.existsDeletedByToken("contract")).thenReturn(true);
    ContractModel contract = contract(ContractStatus.SIGNED);
    when(items.findByContractIdIn(List.of(30L))).thenReturn(List.of(restoredItem(contract)));

    service.restore("contract", ContractViewer.ADMIN);

    InOrder order = inOrder(dependents, items);
    order.verify(dependents).lockByIdIn(List.of(11L));
    order
        .verify(items)
        .findSlotsByDependentIdAndContractStatusIn(
            11L, ContractStatus.SIGNED_AND_NOT_ENDED, STARTS_ON, ENDS_ON);
  }

  @Test
  void restoringDoesNotCollideWithItsOwnSchedule() {
    when(contracts.existsDeletedByToken("contract")).thenReturn(true);
    ContractModel contract = contract(ContractStatus.ACTIVE);
    ContractItemModel restored = restoredItem(contract);
    when(items.findByContractIdIn(List.of(30L))).thenReturn(List.of(restored));
    when(items.findSlotsByDependentIdAndContractStatusIn(
            11L, ContractStatus.SIGNED_AND_NOT_ENDED, STARTS_ON, ENDS_ON))
        .thenReturn(List.of(takenSlot(DayOfWeek.MONDAY, RouteLeg.OUTBOUND, 40L)));
    when(contracts.findStatusesByClientDriverId(3L)).thenReturn(List.of(ContractStatus.ACTIVE));

    ContractResponseDTO response = service.restore("contract", ContractViewer.ADMIN);

    assertThat(response.items()).hasSize(1);
  }

  @Test
  void restoringAContractInANonOverlappingTermChecksItsOwnPeriodAndSucceeds() {
    when(contracts.existsDeletedByToken("contract")).thenReturn(true);
    ContractModel contract = contract(ContractStatus.SIGNED);
    LocalDate nextStart = LocalDate.of(2028, 2, 1);
    LocalDate nextEnd = LocalDate.of(2028, 12, 15);
    contract.setStartsOn(nextStart);
    contract.setEndsOn(nextEnd);
    when(items.findByContractIdIn(List.of(30L))).thenReturn(List.of(restoredItem(contract)));
    when(items.findSlotsByDependentIdAndContractStatusIn(
            11L, ContractStatus.SIGNED_AND_NOT_ENDED, STARTS_ON, ENDS_ON))
        .thenReturn(List.of(takenSlot(DayOfWeek.MONDAY, RouteLeg.OUTBOUND, 50L)));
    when(contracts.findStatusesByClientDriverId(3L)).thenReturn(List.of(ContractStatus.SIGNED));

    ContractResponseDTO response = service.restore("contract", ContractViewer.ADMIN);

    assertThat(response.items()).hasSize(1);
    verify(items)
        .findSlotsByDependentIdAndContractStatusIn(
            11L, ContractStatus.SIGNED_AND_NOT_ENDED, nextStart, nextEnd);
  }

  @Test
  void restoringAnEndedContractSkipsTheSlotCheck() {
    when(contracts.existsDeletedByToken("contract")).thenReturn(true);
    ContractModel contract = contract(ContractStatus.ENDED);
    ContractItemModel restored = restoredItem(contract);
    when(items.findByContractIdIn(List.of(30L))).thenReturn(List.of(restored));
    when(contracts.findStatusesByClientDriverId(3L)).thenReturn(List.of(ContractStatus.ENDED));

    service.restore("contract", ContractViewer.ADMIN);

    verify(items, never())
        .findSlotsByDependentIdAndContractStatusIn(anyLong(), any(), any(), any());
    verify(jobs, never()).enqueue(any(), any());
  }

  @Test
  void restoringASignedContractEnqueuesCompetingRetirementWhileSuspendedDoesNot() {
    when(contracts.existsDeletedByToken("signed-c")).thenReturn(true);
    ContractModel signed = contract(ContractStatus.SIGNED, "signed-c", 31L);
    when(items.findByContractIdIn(List.of(31L))).thenReturn(List.of(restoredItem(signed)));

    service.restore("signed-c", ContractViewer.ADMIN);

    verify(jobs)
        .enqueue(
            JobType.RETIRE_COMPETING_NEGOTIATIONS,
            new RetireCompetingNegotiationsJobHandler.Payload("signed-c"));

    when(contracts.existsDeletedByToken("suspended-c")).thenReturn(true);
    ContractModel suspended = contract(ContractStatus.SUSPENDED, "suspended-c", 32L);
    when(items.findByContractIdIn(List.of(32L))).thenReturn(List.of(restoredItem(suspended)));

    service.restore("suspended-c", ContractViewer.ADMIN);

    verify(jobs, never())
        .enqueue(
            JobType.RETIRE_COMPETING_NEGOTIATIONS,
            new RetireCompetingNegotiationsJobHandler.Payload("suspended-c"));
  }

  @Test
  void restoringOverAnotherActiveContractOfTheLinkIsRefused() {
    when(contracts.existsDeletedByToken("contract")).thenReturn(true);
    when(contracts.existsActiveConflictForRestore("contract")).thenReturn(true);

    assertRefused(
        () -> service.restore("contract", ContractViewer.ADMIN), "409", "contract.active_conflict");
    verify(contracts, never()).restoreByToken(anyString());
  }

  @Test
  void aConcurrentRestoreThatWinsTheActiveIndexIsAConflict() {
    when(contracts.existsDeletedByToken("contract")).thenReturn(true);
    when(contracts.existsActiveConflictForRestore("contract")).thenReturn(false);
    when(contracts.restoreByToken("contract"))
        .thenThrow(new DataIntegrityViolationException("contract_client_driver_active_key"));

    assertRefused(
        () -> service.restore("contract", ContractViewer.ADMIN), "409", "contract.active_conflict");
    verify(items, never()).restoreByContractToken(anyString());
  }

  @Test
  void restoringAContractThatIsNotDeletedIsNotFound() {
    when(contracts.existsDeletedByToken("contract")).thenReturn(false);

    assertRefused(
        () -> service.restore("contract", ContractViewer.ADMIN), "404", "contract.not_found");
  }

  @Test
  void anUnknownContractIsNotFound() {
    when(contracts.findByToken("missing")).thenReturn(Optional.empty());

    assertRefused(
        () -> service.findByToken("missing", ContractViewer.ADMIN), "404", "contract.not_found");
  }

  private void assertRefused(Runnable call, String status, String messageKey) {
    assertThatThrownBy(() -> call.run())
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            error -> {
              assertThat(error.getStatusCode())
                  .isEqualTo(HttpStatus.valueOf(Integer.parseInt(status)));
              assertThat(error.getCode()).isEqualTo(messageKey);
            });
  }

  @Test
  void signingRefusesUnreadyDocumentBeforeCheckingSlots() {
    ContractModel awaiting = contract(ContractStatus.AWAITING_SIGNATURES);
    doThrow(ApiProblemException.conflict("contract.document.not_ready"))
        .when(documents)
        .ensureReadyForSigning(awaiting.getId());

    assertThatThrownBy(
            () ->
                service.update(
                    "contract", statusPatch(ContractStatus.SIGNED), ContractViewer.ADMIN))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            error -> {
              assertThat(error.getStatusCode().value()).isEqualTo(409);
              assertThat(error.getMessageKey()).isEqualTo("contract.document.not_ready");
            });
    assertThat(awaiting.getStatus()).isEqualTo(ContractStatus.AWAITING_SIGNATURES);
    verify(dependents, never()).lockByIdIn(any());
  }

  @Test
  void signingAllowsReadyDocumentAndCancellingSkipsDocumentReadinessCheck() {
    ContractModel readyContract = contract(ContractStatus.AWAITING_SIGNATURES, "ready-c", 31L);

    service.update("ready-c", statusPatch(ContractStatus.SIGNED), ContractViewer.ADMIN);
    assertThat(readyContract.getStatus()).isEqualTo(ContractStatus.SIGNED);
    verify(documents).ensureReadyForSigning(31L);

    ContractModel failedContract = contract(ContractStatus.AWAITING_SIGNATURES, "failed-c", 32L);
    service.update("failed-c", statusPatch(ContractStatus.CANCELLED), ContractViewer.ADMIN);
    assertThat(failedContract.getStatus()).isEqualTo(ContractStatus.CANCELLED);
    verify(documents, never()).ensureReadyForSigning(32L);
  }

  @Test
  void findAllAndLinkListingBatchFetchSchoolAddressesAndIncludeNewFields() {
    carlos.setWaitToleranceMinutes(10);
    ContractModel first = contract(ContractStatus.ACTIVE, "c1", 34L);
    ContractModel second = contract(ContractStatus.ENDED, "c2", 35L);
    ContractItemModel item1 = restoredItem(first);
    item1.setSchoolId(7L);
    ContractItemModel item2 = restoredItem(second);
    item2.setSchoolId(8L);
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
    ContractAdminFilter filter = ContractAdminFilter.none();
    PageRequest pageable = PageRequest.of(0, 10);
    when(adminQueries.findPage(filter, Sort.Direction.DESC, pageable))
        .thenReturn(new PageImpl<>(List.of(first, second)));
    when(contracts.findByClientDriverId(3L)).thenReturn(List.of(first, second));
    when(items.findByContractIdIn(List.of(34L, 35L))).thenReturn(List.of(item1, item2));
    when(schoolService.findAddressesBySchoolIds(List.of(7L, 8L)))
        .thenReturn(Map.of(7L, schoolSevenAddress));

    Page<ContractResponseDTO> adminPage = service.findAll(filter, pageable, ContractViewer.ADMIN);
    assertThat(adminPage.getContent())
        .extracting(
            row -> row.driverWaitToleranceMinutes(),
            row -> row.items().getFirst().schoolAddress(),
            row -> row.items().getFirst().pickupStateUf())
        .containsExactly(tuple(10, schoolSevenAddress, "SP"), tuple(10, null, "SP"));

    List<ContractResponseDTO> linkContracts =
        service.findByClientDriverToken("link", ContractViewer.CLIENT);
    assertThat(linkContracts)
        .extracting(
            row -> row.driverWaitToleranceMinutes(),
            row -> row.items().getFirst().schoolAddress(),
            row -> row.items().getFirst().pickupStateUf())
        .containsExactly(tuple(10, schoolSevenAddress, "SP"), tuple(10, null, "SP"));
    verify(schoolService, times(2)).findAddressesBySchoolIds(List.of(7L, 8L));
  }

  @Test
  void findAllListsTheFilteredPageNewestActivityFirstByDefault() {
    ContractModel failed = contract(ContractStatus.AWAITING_SIGNATURES, "failed-c", 33L);
    ContractAdminFilter filter = ContractAdminFilter.none();
    PageRequest pageable = PageRequest.of(0, 10);
    when(adminQueries.findPage(filter, Sort.Direction.DESC, pageable))
        .thenReturn(new PageImpl<>(List.of(failed)));

    Page<ContractResponseDTO> page = service.findAll(filter, pageable, ContractViewer.ADMIN);

    assertThat(page.getContent())
        .extracting(ContractResponseDTO::token)
        .containsExactly("failed-c");
    verify(adminQueries).findPage(filter, Sort.Direction.DESC, pageable);
  }

  @Test
  void findAllOrdersByTheDirectionAskedForTheLastActivity() {
    ContractAdminFilter filter = ContractAdminFilter.none();
    PageRequest ascending = PageRequest.of(0, 10, Sort.by(Sort.Direction.ASC, "updatedAt"));
    PageRequest descending = PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "updatedAt"));
    when(adminQueries.findPage(any(), any(), any())).thenReturn(Page.empty());

    service.findAll(filter, ascending, ContractViewer.ADMIN);
    service.findAll(filter, descending, ContractViewer.ADMIN);

    verify(adminQueries).findPage(filter, Sort.Direction.ASC, ascending);
    verify(adminQueries).findPage(filter, Sort.Direction.DESC, descending);
  }

  @Test
  void findAllRefusesToSortByAnythingButTheLastActivity() {
    ContractAdminFilter filter = ContractAdminFilter.none();

    for (Sort sort :
        List.of(
            Sort.by("createdAt"),
            Sort.by("updatedAt").and(Sort.by("id")),
            Sort.by("updatedAt").and(Sort.by("updatedAt")))) {
      assertThatThrownBy(
              () -> service.findAll(filter, PageRequest.of(0, 10, sort), ContractViewer.ADMIN))
          .isInstanceOfSatisfying(
              ApiProblemException.class,
              error -> {
                assertThat(error.getStatusCode().value()).isEqualTo(400);
                assertThat(error.getMessageKey()).isEqualTo("contract.sort.invalid");
              });
    }
    verifyNoInteractions(adminQueries);
  }

  private ScheduleSlotRequestDTO outbound() {
    return new ScheduleSlotRequestDTO(
        DayOfWeek.MONDAY, RouteLeg.OUTBOUND, OperationShift.MORNING, LocalTime.of(6, 40));
  }

  private ContractUpdateRequestDTO statusPatch(ContractStatus status) {
    return new ContractUpdateRequestDTO(JsonNullable.of(status));
  }

  private ContractModel contract(ContractStatus status) {
    return contract(status, "contract", 30L);
  }

  private ContractModel contract(ContractStatus status, String token, Long id) {
    ContractModel contract = new ContractModel();
    contract.setId(id);
    contract.setToken(token);
    contract.setClientDriver(link);
    contract.setStatus(status);
    contract.setStartsOn(STARTS_ON);
    contract.setEndsOn(ENDS_ON);
    contract.setTotalAmount(new BigDecimal("4200.00"));
    contract.setInstallments(12);
    when(contracts.findByToken(token)).thenReturn(Optional.of(contract));
    return contract;
  }

  private ScheduleSlotModel takenSlot(DayOfWeek weekday, RouteLeg leg) {
    return takenSlot(weekday, leg, 50L);
  }

  private ScheduleSlotModel takenSlot(DayOfWeek weekday, RouteLeg leg, Long scheduleId) {
    ScheduleModel schedule = new ScheduleModel();
    schedule.setId(scheduleId);
    ScheduleSlotModel slot = new ScheduleSlotModel();
    slot.setWeekday(weekday);
    slot.setLeg(leg);
    schedule.addSlot(slot);
    return slot;
  }

  private ContractItemModel restoredItem(ContractModel contract) {
    ScheduleSlotModel ownSlot = takenSlot(DayOfWeek.MONDAY, RouteLeg.OUTBOUND, 40L);
    ownSlot.setShift(OperationShift.MORNING);
    ownSlot.setPickupTime(LocalTime.of(6, 40));
    ContractItemModel item = new ContractItemModel();
    item.setContract(contract);
    item.setDependentId(11L);
    item.setSchoolId(7L);
    item.setPickupCityId(9L);
    item.setSnapshot(snapshot("lucas", "Escola Municipal", "Campinas"));
    item.setPickupStreet("Rua A");
    item.setSchedule(ownSlot.getSchedule());
    return item;
  }

  private ContractItemModel.Snapshot snapshot(String dependent, String schoolName, String city) {
    return new ContractItemModel.Snapshot(
        ContractItemModel.Snapshot.CURRENT_VERSION,
        new ContractItemModel.Snapshot.Dependent(dependent, LocalDate.of(2018, 5, 10)),
        new ContractItemModel.Snapshot.School(schoolName),
        new ContractItemModel.Snapshot.Pickup(city, "SP"));
  }

  private record DependentToken(Long getId, String getToken)
      implements DependentRepository.IdAndToken {}

  private record SchoolToken(Long getId, String getToken) implements SchoolRepository.IdAndToken {}

  private record CityToken(Long getId, String getToken) implements CityRepository.IdAndToken {}

  private record VehicleToken(Long getId, String getToken)
      implements VehicleRepository.IdAndToken {}

  private void registerDependent(
      String token, Long id, Long clientId, Long schoolId, AddressModel address) {
    DependentModel dependent = new DependentModel();
    dependent.setId(id);
    dependent.setToken(token);
    dependent.setName(token);
    dependent.setClientId(clientId);
    dependent.setSchoolId(schoolId);
    if (address != null) {
      dependent.setAddressId(address.getId());
      when(addresses.findById(address.getId())).thenReturn(Optional.of(address));
    }
    when(dependents.findByToken(token)).thenReturn(Optional.of(dependent));
    when(dependents.lockByToken(token)).thenReturn(Optional.of(dependent));
  }

  private AddressModel address(Long id, String street, String number) {
    AddressModel address = new AddressModel();
    address.setId(id);
    address.setCity(campinas);
    address.setStreet(street);
    address.setNumber(number);
    return address;
  }

  private UserModel user(String name) {
    UserModel user = new UserModel();
    user.setName(name);
    return user;
  }
}
