package br.com.vanep.contract.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import br.com.vanep.address.model.AddressModel;
import br.com.vanep.address.repository.AddressRepository;
import br.com.vanep.city.model.CityModel;
import br.com.vanep.city.repository.CityRepository;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.enums.LinkOrigin;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contract.dto.ContractedSlotDTO;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.country.model.CountryModel;
import br.com.vanep.country.repository.CountryRepository;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.routepassenger.dto.RoutePassengerDTO;
import br.com.vanep.routepassenger.enums.PassengerSource;
import br.com.vanep.schedule.model.ScheduleModel;
import br.com.vanep.schedule.model.ScheduleSlotModel;
import br.com.vanep.school.model.SchoolModel;
import br.com.vanep.school.repository.SchoolRepository;
import br.com.vanep.shared.SqlStatementCounter;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.shared.enums.SchoolShift;
import br.com.vanep.state.model.StateModel;
import br.com.vanep.state.repository.StateRepository;
import br.com.vanep.unlinkedpassenger.model.UnlinkedPassengerModel;
import br.com.vanep.unlinkedpassenger.repository.UnlinkedPassengerRepository;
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
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class ContractRepositoryTest {

  private static final LocalDate STARTS_ON = LocalDate.of(2027, 2, 1);
  private static final LocalDate MONDAY_IN_TERM = LocalDate.of(2027, 3, 1);
  private static final List<ContractStatus> RIDING = List.of(ContractStatus.ACTIVE);
  private static final List<ContractStatus> SEAT_HOLDING =
      List.of(
          ContractStatus.AWAITING_SIGNATURES,
          ContractStatus.SIGNED,
          ContractStatus.ACTIVE,
          ContractStatus.SUSPENDED);

  @Autowired private ContractRepository contracts;
  @Autowired private ContractItemRepository items;
  @Autowired private ClientDriverRepository links;
  @Autowired private ClientRepository clients;
  @Autowired private DriverRepository drivers;
  @Autowired private UserRepository users;
  @Autowired private DependentRepository dependents;
  @Autowired private VehicleRepository vehicles;
  @Autowired private UnlinkedPassengerRepository unlinkedPassengers;
  @Autowired private AddressRepository addresses;
  @Autowired private SchoolRepository schools;
  @Autowired private CityRepository cities;
  @Autowired private StateRepository states;
  @Autowired private CountryRepository countries;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate transactions;
  @Autowired private EntityManagerFactory entityManagerFactory;

  private CityModel city;
  private ClientModel client;
  private SchoolModel school;
  private ClientDriverModel link;
  private DependentModel lucas;
  private DependentModel ana;

  @BeforeEach
  void setUp() {
    city = createCity();
    school = createSchool();
    client = createClient("client@vanep.com", "10000000001");
    link = createLink(client, createDriver("driver@vanep.com", "11144477735"));
    lucas = createDependent(client, "Lucas");
    ana = createDependent(client, "Ana");
  }

  @Test
  void savesAContractWithTwoItemsAndReadsTheItemsWithTheirSlots() {
    ContractModel contract =
        contracts.save(
            newContract(
                link,
                ContractStatus.ACTIVE,
                newItem(lucas, RouteLeg.OUTBOUND),
                newItem(ana, RouteLeg.OUTBOUND)));

    List<ContractItemModel> found = items.findByContractIdIn(List.of(contract.getId()));

    assertThat(found)
        .extracting(item -> item.getSnapshot().dependent().name())
        .containsExactlyInAnyOrder("Lucas", "Ana");
    ContractItemModel first = found.getFirst();
    assertThat(first.getSnapshot().school().name()).isEqualTo("Escola Municipal");
    assertThat(first.getPickupStreet()).isEqualTo("Rua A");
    assertThat(first.getSnapshot().pickup().cityName()).isEqualTo("Campinas");
    assertThat(first.getPickupCityId()).isEqualTo(city.getId());
    assertThat(first.getSchedule().getSlots())
        .extracting(slot -> slot.getLeg())
        .containsExactly(RouteLeg.OUTBOUND);
  }

  @Test
  void findsAContractByTokenWithTheLinkAndBothParties() {
    ContractModel saved =
        contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND)));

    ContractModel found = contracts.findByToken(saved.getToken()).orElseThrow();

    assertThat(found.getClientDriver().getToken()).isEqualTo(link.getToken());
    assertThat(found.getClientDriver().getClient().getUser().getEmail())
        .isEqualTo("client@vanep.com");
    assertThat(found.getClientDriver().getDriver().getUser().getEmail())
        .isEqualTo("driver@vanep.com");
  }

  @Test
  void listsTheContractsOfALinkAndOnlyThatLink() {
    contracts.save(newContract(link, ContractStatus.ENDED, newItem(lucas, RouteLeg.OUTBOUND)));
    contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND)));
    ClientDriverModel otherLink =
        createLink(
            createClient("other@vanep.com", "20000000002"),
            createDriver("other-driver@vanep.com", "52998224725"));
    contracts.save(newContract(otherLink, ContractStatus.ACTIVE));

    assertThat(contracts.findByClientDriverId(link.getId()))
        .extracting(contract -> contract.getStatus())
        .containsExactlyInAnyOrder(ContractStatus.ENDED, ContractStatus.ACTIVE);
    assertThat(contracts.findStatusesByClientDriverId(link.getId()))
        .containsExactlyInAnyOrder(ContractStatus.ENDED, ContractStatus.ACTIVE);
  }

  @Test
  void findsTheActiveContractOfALinkOnlyWhenThereIsOne() {
    contracts.save(newContract(link, ContractStatus.ENDED, newItem(lucas, RouteLeg.OUTBOUND)));

    assertThat(contracts.findActiveByClientDriverId(link.getId())).isEmpty();

    ContractModel active =
        contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND)));

    assertThat(contracts.findActiveByClientDriverId(link.getId()))
        .get()
        .extracting(contract -> contract.getId())
        .isEqualTo(active.getId());
  }

  @Test
  void returnsTheSlotsOfTheDependentsSignedContractsNotEndedWithTheirSchedules() {
    ContractModel active =
        contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND)));
    ClientDriverModel secondDriverLink =
        createLink(client, createDriver("second@vanep.com", "52998224725"));
    ContractModel suspended =
        contracts.save(
            newContract(
                secondDriverLink, ContractStatus.SUSPENDED, newItem(lucas, RouteLeg.RETURN)));
    ContractModel signed =
        contracts.save(newContract(link, ContractStatus.SIGNED, newItem(lucas, RouteLeg.RETURN)));
    contracts.save(newContract(link, ContractStatus.ENDED, newItem(lucas, RouteLeg.RETURN)));
    contracts.save(newContract(link, ContractStatus.CANCELLED, newItem(lucas, RouteLeg.OUTBOUND)));
    contracts.save(newContract(link, ContractStatus.TERMINATED, newItem(lucas, RouteLeg.OUTBOUND)));
    contracts.save(newContract(link, ContractStatus.SUPERSEDED, newItem(lucas, RouteLeg.OUTBOUND)));
    contracts.save(
        newContract(secondDriverLink, ContractStatus.ACTIVE, newItem(ana, RouteLeg.RETURN)));

    List<ScheduleSlotModel> slots =
        items.findSlotsByDependentIdAndContractStatusIn(
            lucas.getId(),
            ContractStatus.SIGNED_AND_NOT_ENDED,
            STARTS_ON,
            STARTS_ON.plusMonths(10));

    assertThat(slots)
        .extracting(slot -> slot.getSchedule().getId(), slot -> slot.getLeg())
        .containsExactlyInAnyOrder(
            tuple(scheduleIdOf(active), RouteLeg.OUTBOUND),
            tuple(scheduleIdOf(suspended), RouteLeg.RETURN),
            tuple(scheduleIdOf(signed), RouteLeg.RETURN));
  }

  @Test
  void findsTakenSlotsOnlyWhenContractTermsOverlapIncludingBoundaryDays() {
    ContractModel active2027 =
        newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND));
    active2027.setStartsOn(LocalDate.of(2027, 2, 1));
    active2027.setEndsOn(LocalDate.of(2027, 12, 15));
    contracts.save(active2027);

    ClientDriverModel secondDriverLink =
        createLink(client, createDriver("second2028@vanep.com", "52998224725"));
    ContractModel signed2028 =
        newContract(secondDriverLink, ContractStatus.SIGNED, newItem(lucas, RouteLeg.OUTBOUND));
    signed2028.setStartsOn(LocalDate.of(2028, 2, 1));
    signed2028.setEndsOn(LocalDate.of(2028, 12, 15));
    contracts.save(signed2028);

    ContractModel awaiting2027 =
        newContract(
            secondDriverLink, ContractStatus.AWAITING_SIGNATURES, newItem(lucas, RouteLeg.RETURN));
    awaiting2027.setStartsOn(LocalDate.of(2027, 2, 1));
    awaiting2027.setEndsOn(LocalDate.of(2027, 12, 15));
    contracts.save(awaiting2027);

    // Day immediately after 2027 ends until before 2028 starts does not overlap either contract.
    assertThat(
            items.findSlotsByDependentIdAndContractStatusIn(
                lucas.getId(),
                ContractStatus.SIGNED_AND_NOT_ENDED,
                LocalDate.of(2027, 12, 16),
                LocalDate.of(2028, 1, 31)))
        .isEmpty();

    // Querying 2027 returns only the 2027 contract, not the 2028 contract or AWAITING_SIGNATURES.
    assertThat(
            items.findSlotsByDependentIdAndContractStatusIn(
                lucas.getId(),
                ContractStatus.SIGNED_AND_NOT_ENDED,
                LocalDate.of(2027, 2, 1),
                LocalDate.of(2027, 12, 15)))
        .extracting(slot -> slot.getSchedule().getId(), slot -> slot.getLeg())
        .containsExactly(tuple(scheduleIdOf(active2027), RouteLeg.OUTBOUND));

    // Previous year ending the day before does not overlap.
    assertThat(
            items.findSlotsByDependentIdAndContractStatusIn(
                lucas.getId(),
                ContractStatus.SIGNED_AND_NOT_ENDED,
                LocalDate.of(2026, 2, 1),
                LocalDate.of(2027, 1, 31)))
        .isEmpty();

    // Overlapping terms return the taken slot.
    assertThat(
            items.findSlotsByDependentIdAndContractStatusIn(
                lucas.getId(),
                ContractStatus.SIGNED_AND_NOT_ENDED,
                LocalDate.of(2027, 11, 1),
                LocalDate.of(2028, 1, 15)))
        .extracting(slot -> slot.getSchedule().getId(), slot -> slot.getLeg())
        .containsExactly(tuple(scheduleIdOf(active2027), RouteLeg.OUTBOUND));

    // Touching on the end date (2027-12-15) still overlaps.
    assertThat(
            items.findSlotsByDependentIdAndContractStatusIn(
                lucas.getId(),
                ContractStatus.SIGNED_AND_NOT_ENDED,
                LocalDate.of(2027, 12, 15),
                LocalDate.of(2028, 1, 31)))
        .extracting(slot -> slot.getSchedule().getId(), slot -> slot.getLeg())
        .containsExactly(tuple(scheduleIdOf(active2027), RouteLeg.OUTBOUND));

    // Touching on the start date (2027-02-01) still overlaps.
    assertThat(
            items.findSlotsByDependentIdAndContractStatusIn(
                lucas.getId(),
                ContractStatus.SIGNED_AND_NOT_ENDED,
                LocalDate.of(2026, 6, 1),
                LocalDate.of(2027, 2, 1)))
        .extracting(slot -> slot.getSchedule().getId(), slot -> slot.getLeg())
        .containsExactly(tuple(scheduleIdOf(active2027), RouteLeg.OUTBOUND));
  }

  @Test
  void findsContractedSlotsOfMultipleDependentsInOneQueryWithEndDate() {
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    ContractModel signed =
        newContract(link, ContractStatus.SIGNED, newItem(lucas, RouteLeg.OUTBOUND));
    signed.setStartsOn(LocalDate.of(2027, 2, 1));
    signed.setEndsOn(LocalDate.of(2027, 12, 15));
    contracts.save(signed);

    ClientDriverModel secondLink =
        createLink(client, createDriver("second-taken@vanep.com", "52998224725"));
    ContractModel suspended =
        newContract(secondLink, ContractStatus.SUSPENDED, newItem(ana, RouteLeg.RETURN));
    suspended.setStartsOn(LocalDate.of(2027, 2, 1));
    suspended.setEndsOn(LocalDate.of(2027, 12, 15));
    contracts.save(suspended);

    ContractModel awaiting =
        newContract(
            secondLink, ContractStatus.AWAITING_SIGNATURES, newItem(lucas, RouteLeg.RETURN));
    awaiting.setStartsOn(LocalDate.of(2027, 2, 1));
    awaiting.setEndsOn(LocalDate.of(2027, 12, 15));
    contracts.save(awaiting);

    ContractModel ended = newContract(link, ContractStatus.ENDED, newItem(ana, RouteLeg.OUTBOUND));
    ended.setStartsOn(LocalDate.of(2027, 2, 1));
    ended.setEndsOn(LocalDate.of(2027, 12, 15));
    contracts.save(ended);

    ContractModel cancelled =
        newContract(link, ContractStatus.CANCELLED, newItem(ana, RouteLeg.OUTBOUND));
    cancelled.setStartsOn(LocalDate.of(2027, 2, 1));
    cancelled.setEndsOn(LocalDate.of(2027, 12, 15));
    contracts.save(cancelled);

    ContractModel terminated =
        newContract(link, ContractStatus.TERMINATED, newItem(ana, RouteLeg.OUTBOUND));
    terminated.setStartsOn(LocalDate.of(2027, 2, 1));
    terminated.setEndsOn(LocalDate.of(2027, 12, 15));
    contracts.save(terminated);

    ContractModel superseded =
        newContract(link, ContractStatus.SUPERSEDED, newItem(ana, RouteLeg.OUTBOUND));
    superseded.setStartsOn(LocalDate.of(2027, 2, 1));
    superseded.setEndsOn(LocalDate.of(2027, 12, 15));
    contracts.save(superseded);

    ContractModel softDeleted =
        newContract(secondLink, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.RETURN));
    softDeleted.setStartsOn(LocalDate.of(2027, 2, 1));
    softDeleted.setEndsOn(LocalDate.of(2027, 12, 15));
    softDeleted = contracts.save(softDeleted);
    contracts.delete(softDeleted);

    List<ContractedSlotDTO> found =
        items.findContractedSlotsOfDependents(
            List.of(lucas.getId(), ana.getId()),
            ContractStatus.SIGNED_AND_NOT_ENDED,
            LocalDate.of(2027, 3, 1));
    assertThat(found)
        .containsExactlyInAnyOrder(
            new ContractedSlotDTO(
                lucas.getId(), DayOfWeek.MONDAY, RouteLeg.OUTBOUND, LocalDate.of(2027, 12, 15)),
            new ContractedSlotDTO(
                ana.getId(), DayOfWeek.MONDAY, RouteLeg.RETURN, LocalDate.of(2027, 12, 15)));

    // Ends on exact desiredStartDate still counts; day after endsOn does not.
    assertThat(
            items.findContractedSlotsOfDependents(
                List.of(lucas.getId(), ana.getId()),
                ContractStatus.SIGNED_AND_NOT_ENDED,
                LocalDate.of(2027, 12, 15)))
        .hasSize(2);
    assertThat(
            items.findContractedSlotsOfDependents(
                List.of(lucas.getId(), ana.getId()),
                ContractStatus.SIGNED_AND_NOT_ENDED,
                LocalDate.of(2027, 12, 16)))
        .isEmpty();

    long withOne =
        counter.countStatements(
            () ->
                transactions.execute(
                    status -> {
                      status.setRollbackOnly();
                      return items.findContractedSlotsOfDependents(
                          List.of(lucas.getId()),
                          ContractStatus.SIGNED_AND_NOT_ENDED,
                          LocalDate.of(2027, 3, 1));
                    }));
    long withTwo =
        counter.countStatements(
            () ->
                transactions.execute(
                    status -> {
                      status.setRollbackOnly();
                      return items.findContractedSlotsOfDependents(
                          List.of(lucas.getId(), ana.getId()),
                          ContractStatus.SIGNED_AND_NOT_ENDED,
                          LocalDate.of(2027, 3, 1));
                    }));
    assertThat(withOne).isEqualTo(1);
    assertThat(withTwo).isEqualTo(1);
  }

  @Test
  void generatesOpaqueTokensForTheContractAndItsItems() {
    ContractModel saved =
        contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND)));

    assertThat(saved.getToken()).isNotBlank().doesNotContain("-");
    assertThat(saved.getItems())
        .allSatisfy(item -> assertThat(item.getToken()).isNotBlank().doesNotContain("-"));
  }

  @Test
  void softDeleteHidesTheContractItsItemsAndSchedulesButKeepsTheRows() {
    ContractModel saved =
        contracts.save(
            newContract(
                link,
                ContractStatus.ACTIVE,
                newItem(lucas, RouteLeg.OUTBOUND),
                newItem(ana, RouteLeg.OUTBOUND)));

    contracts.delete(contracts.findByToken(saved.getToken()).orElseThrow());

    assertThat(contracts.findByToken(saved.getToken())).isEmpty();
    assertThat(contracts.findByClientDriverId(link.getId())).isEmpty();
    assertThat(items.findByContractIdIn(List.of(saved.getId()))).isEmpty();
    assertThat(
            items.findSlotsByDependentIdAndContractStatusIn(
                lucas.getId(),
                ContractStatus.SIGNED_AND_NOT_ENDED,
                STARTS_ON,
                STARTS_ON.plusMonths(10)))
        .isEmpty();
    assertThat(countSoftDeleted("contract")).isEqualTo(1);
    assertThat(countSoftDeleted("contract_item")).isEqualTo(2);
    assertThat(countSoftDeleted("schedule")).isEqualTo(2);
    assertThat(countSoftDeleted("schedule_slot")).isEqualTo(2);
  }

  @Test
  void findsTheItemsOfSeveralContractsInOneQuery() {
    ContractModel ended =
        contracts.save(newContract(link, ContractStatus.ENDED, newItem(lucas, RouteLeg.OUTBOUND)));
    ContractModel active =
        contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(ana, RouteLeg.RETURN)));

    assertThat(items.findByContractIdIn(List.of(ended.getId(), active.getId())))
        .extracting(
            item -> item.getContract().getId(), item -> item.getSnapshot().dependent().name())
        .containsExactly(tuple(ended.getId(), "Lucas"), tuple(active.getId(), "Ana"));
  }

  @Test
  void findsTheLinkTokenOfAContract() {
    ContractModel saved =
        contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND)));

    assertThat(contracts.findClientDriverTokenByToken(saved.getToken())).contains(link.getToken());
    assertThat(contracts.findClientDriverTokenByToken("missing")).isEmpty();
  }

  @Test
  void restoringBringsBackTheContractItsItemsSchedulesAndSlots() {
    ContractModel saved =
        contracts.save(
            newContract(
                link,
                ContractStatus.ACTIVE,
                newItem(lucas, RouteLeg.OUTBOUND),
                newItem(ana, RouteLeg.OUTBOUND)));
    contracts.delete(contracts.findByToken(saved.getToken()).orElseThrow());
    assertThat(contracts.existsDeletedByToken(saved.getToken())).isTrue();

    transactions.executeWithoutResult(
        status -> {
          contracts.restoreByToken(saved.getToken());
          items.restoreByContractToken(saved.getToken());
          items.restoreSchedulesByContractToken(saved.getToken());
          items.restoreSlotsByContractToken(saved.getToken());
        });

    assertThat(contracts.existsDeletedByToken(saved.getToken())).isFalse();
    assertThat(items.findByContractIdIn(List.of(saved.getId())))
        .allSatisfy(item -> assertThat(item.getSchedule().getSlots()).hasSize(1))
        .hasSize(2);
    assertThat(countSoftDeleted("contract_item")).isZero();
    assertThat(countSoftDeleted("schedule")).isZero();
    assertThat(countSoftDeleted("schedule_slot")).isZero();
  }

  @Test
  void aDeletedActiveContractConflictsOnRestoreOnlyWithAnotherActiveOfTheSameLink() {
    ContractModel deletedActive =
        contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND)));
    ContractModel deletedEnded =
        contracts.save(newContract(link, ContractStatus.ENDED, newItem(lucas, RouteLeg.OUTBOUND)));
    contracts.delete(contracts.findByToken(deletedActive.getToken()).orElseThrow());
    contracts.delete(contracts.findByToken(deletedEnded.getToken()).orElseThrow());

    assertThat(contracts.existsActiveConflictForRestore(deletedActive.getToken())).isFalse();

    contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND)));

    assertThat(contracts.existsActiveConflictForRestore(deletedActive.getToken())).isTrue();
    assertThat(contracts.existsActiveConflictForRestore(deletedEnded.getToken())).isFalse();
  }

  @Test
  void findsTheRoutePassengersOfTheDriversActiveContractWithTheCopiedPickup() {
    ContractModel active =
        contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND)));
    String itemToken = active.getItems().iterator().next().getToken();

    List<RoutePassengerDTO> passengers = findMondayMorningPassengers(MONDAY_IN_TERM);

    assertThat(passengers)
        .singleElement()
        .satisfies(
            passenger -> {
              assertThat(passenger.source()).isEqualTo(PassengerSource.CONTRACT_ITEM);
              assertThat(passenger.token()).isEqualTo(itemToken);
              assertThat(passenger.name()).isEqualTo("Lucas");
              assertThat(passenger.schoolToken()).isEqualTo(school.getToken());
              assertThat(passenger.leg()).isEqualTo(RouteLeg.OUTBOUND);
              assertThat(passenger.pickupTime()).isEqualTo(LocalTime.of(6, 40));
              assertThat(passenger.pickupStreet()).isEqualTo("Rua A");
              assertThat(passenger.pickupCityToken()).isEqualTo(city.getToken());
            });
  }

  @Test
  void aSuspendedContractPutsNobodyOnTheRoute() {
    contracts.save(newContract(link, ContractStatus.SUSPENDED, newItem(lucas, RouteLeg.OUTBOUND)));

    assertThat(findMondayMorningPassengers(MONDAY_IN_TERM)).isEmpty();
  }

  @Test
  void anActiveContractOutsideItsPeriodPutsNobodyOnTheRoute() {
    contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND)));

    assertThat(findMondayMorningPassengers(STARTS_ON.minusWeeks(1))).isEmpty();
    assertThat(findMondayMorningPassengers(LocalDate.of(2028, 1, 3))).isEmpty();
  }

  @Test
  void anotherShiftOrWeekdayReturnsNobody() {
    contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND)));

    assertThat(
            items.findRoutePassengers(
                driverId(), MONDAY_IN_TERM, DayOfWeek.MONDAY, OperationShift.AFTERNOON))
        .isEmpty();
    assertThat(
            items.findRoutePassengers(
                driverId(), MONDAY_IN_TERM.plusDays(1), DayOfWeek.TUESDAY, OperationShift.MORNING))
        .isEmpty();
  }

  @Test
  void aDeletedContractPutsNobodyOnTheRoute() {
    ContractModel active =
        contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND)));

    contracts.delete(active);

    assertThat(findMondayMorningPassengers(MONDAY_IN_TERM)).isEmpty();
  }

  @Test
  void anotherDriversContractsAreNotRoutePassengers() {
    contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND)));
    DriverModel otherDriver = createDriver("other@vanep.com", "52998224725");

    assertThat(
            items.findRoutePassengers(
                otherDriver.getId(), MONDAY_IN_TERM, DayOfWeek.MONDAY, OperationShift.MORNING))
        .isEmpty();
  }

  @Test
  void findsTheRoutePassengersInOneStatementWhateverTheirNumber() {
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND)));
    long withOne = counter.countStatements(() -> findMondayMorningPassengers(MONDAY_IN_TERM));

    for (int index = 2; index <= 4; index++) {
      ClientModel otherClient = createClient("client" + index + "@vanep.com", "2000000000" + index);
      ClientDriverModel otherLink = createLink(otherClient, link.getDriver());
      DependentModel dependent = createDependent(otherClient, "Dependent " + index);
      contracts.save(
          newContract(otherLink, ContractStatus.ACTIVE, newItem(dependent, RouteLeg.OUTBOUND)));
    }
    long withFour = counter.countStatements(() -> findMondayMorningPassengers(MONDAY_IN_TERM));

    assertThat(findMondayMorningPassengers(MONDAY_IN_TERM)).hasSize(4);
    assertThat(withOne).isEqualTo(1);
    assertThat(withFour).isEqualTo(1);
  }

  @Test
  void anEndedContractKeepsItsItemAfterTheDependentTheSchoolAndTheCityAreRemoved() {
    ContractModel ended =
        contracts.save(newContract(link, ContractStatus.ENDED, newItem(lucas, RouteLeg.OUTBOUND)));
    dependents.delete(lucas);
    schools.delete(school);
    cities.delete(city);

    assertThat(items.findByContractIdIn(List.of(ended.getId())))
        .extracting(item -> item.getSnapshot().dependent().name())
        .containsExactly("Lucas");
    assertThat(dependents.findTokensByIdIn(List.of(lucas.getId())))
        .extracting(row -> row.getToken())
        .containsExactly(lucas.getToken());
    assertThat(schools.findTokensByIdIn(List.of(school.getId())))
        .extracting(row -> row.getToken())
        .containsExactly(school.getToken());
    assertThat(cities.findTokensByIdIn(List.of(city.getId())))
        .extracting(row -> row.getToken())
        .containsExactly(city.getToken());
  }

  @Test
  void readsTheItemsOfSeveralContractsInOneStatementWhateverTheirRegistry() {
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND)));
    long withOne = countItemReads(counter);

    for (int index = 2; index <= 4; index++) {
      CityModel otherCity = createCityInState(city.getState(), "Cidade " + index);
      SchoolModel otherSchool = createSchool("Escola " + index, otherCity);
      DependentModel dependent = createDependent(client, "Dependent " + index);
      contracts.save(
          newContract(
              link,
              ContractStatus.ENDED,
              newItem(dependent, RouteLeg.OUTBOUND, otherSchool, otherCity)));
    }
    long withFour = countItemReads(counter);

    assertThat(withOne).isEqualTo(withFour);
  }

  @Test
  void filteringByAVanKeepsItsContractsAndTheContractsWithoutAVan() {
    Long vanA = createVehicle("VANA001").getId();
    Long vanB = createVehicle("VANB001").getId();
    DependentModel bia = createDependent(client, "Bia");
    ContractModel lucasContract =
        newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND));
    saveWithVehicle(lucasContract, vanA);
    saveWithVehicle(
        newContract(link, ContractStatus.ACTIVE, newItem(ana, RouteLeg.OUTBOUND)), vanB);
    ContractModel biaContract =
        contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(bia, RouteLeg.OUTBOUND)));

    assertThat(items.findStudentsOfDriver(driverId(), vanA, MONDAY_IN_TERM))
        .extracting(row -> row.dependentName(), row -> row.vehicleId(), row -> row.contractToken())
        .containsExactlyInAnyOrder(
            tuple("Lucas", vanA, lucasContract.getToken()),
            tuple("Bia", null, biaContract.getToken()));
    assertThat(items.findStudentsOfDriver(driverId(), null, MONDAY_IN_TERM))
        .extracting(row -> row.dependentName())
        .containsExactlyInAnyOrder("Lucas", "Ana", "Bia");
    assertThat(items.countDependents(driverId(), vanB, MONDAY_IN_TERM, RIDING)).isEqualTo(2);
    assertThat(items.countDependents(driverId(), null, MONDAY_IN_TERM, RIDING)).isEqualTo(3);
    assertThat(items.countPassengersByShift(driverId(), vanB, MONDAY_IN_TERM, RIDING))
        .extracting(count -> count.shift(), count -> count.passengers())
        .containsExactly(tuple(OperationShift.MORNING, 2L));
  }

  @Test
  void aContractWhoseVanLeftServiceCountsInEveryVan() {
    VehicleModel deactivated = createVehicle("VANC001");
    VehicleModel removed = createVehicle("VAND001");
    Long vanB = createVehicle("VANB001").getId();
    saveWithVehicle(
        newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND)),
        deactivated.getId());
    saveWithVehicle(
        newContract(link, ContractStatus.ACTIVE, newItem(ana, RouteLeg.OUTBOUND)), removed.getId());
    deactivated.setActive(false);
    vehicles.save(deactivated);
    vehicles.delete(removed);

    assertThat(items.findStudentsOfDriver(driverId(), vanB, MONDAY_IN_TERM))
        .extracting(row -> row.dependentName())
        .containsExactlyInAnyOrder("Lucas", "Ana");
    assertThat(items.countDependents(driverId(), vanB, MONDAY_IN_TERM, RIDING)).isEqualTo(2);
    assertThat(items.countPassengersByShift(driverId(), vanB, MONDAY_IN_TERM, RIDING))
        .extracting(count -> count.passengers())
        .containsExactly(2L);
    assertThat(vehicles.findTokensByIdIn(List.of(removed.getId())))
        .extracting(row -> row.getToken())
        .containsExactly(removed.getToken());
  }

  @Test
  void aVanIsInUseOnlyWhileOneOfItsContractsIsInProgress() {
    Long vanA = createVehicle("VANA001").getId();
    Long vanB = createVehicle("VANB001").getId();
    saveWithVehicle(
        newContract(link, ContractStatus.ENDED, newItem(lucas, RouteLeg.OUTBOUND)), vanA);
    saveWithVehicle(
        newContract(link, ContractStatus.CANCELLED, newItem(lucas, RouteLeg.OUTBOUND)), vanA);
    ContractModel removed =
        newContract(link, ContractStatus.ACTIVE, newItem(ana, RouteLeg.OUTBOUND));
    removed.setVehicleId(vanA);
    contracts.delete(contracts.save(removed));

    assertThat(contracts.existsByVehicleIdAndStatusIn(vanA, ContractStatus.IN_PROGRESS)).isFalse();

    saveWithVehicle(
        newContract(link, ContractStatus.AWAITING_SIGNATURES, newItem(ana, RouteLeg.OUTBOUND)),
        vanA);

    assertThat(contracts.existsByVehicleIdAndStatusIn(vanA, ContractStatus.IN_PROGRESS)).isTrue();
    assertThat(contracts.existsByVehicleIdAndStatusIn(vanB, ContractStatus.IN_PROGRESS)).isFalse();
  }

  @Test
  void listsActiveContractsInForceAndSignedContractsNotEndedWithStartsOnAndVehicleFilter() {
    Long vanA = createVehicle("VANA001").getId();
    Long vanB = createVehicle("VANB001").getId();
    LocalDate today = LocalDate.of(2026, 12, 20);
    LocalDate feb2027 = LocalDate.of(2027, 2, 1);

    ContractModel activeInForce =
        newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND));
    activeInForce.setStartsOn(today.minusMonths(2));
    activeInForce.setEndsOn(today.plusMonths(2));
    activeInForce.setVehicleId(vanA);
    contracts.save(activeInForce);

    ClientDriverModel secondLink =
        createLink(createClient("second-upcoming@vanep.com", "39053344705"), link.getDriver());
    DependentModel pedro = createDependent(secondLink.getClient(), "Pedro");
    ContractModel signedUpcoming =
        newContract(secondLink, ContractStatus.SIGNED, newItem(pedro, RouteLeg.OUTBOUND));
    signedUpcoming.setStartsOn(feb2027);
    signedUpcoming.setEndsOn(LocalDate.of(2027, 12, 15));
    signedUpcoming.setVehicleId(vanB);
    contracts.save(signedUpcoming);

    // Included: SIGNED with endsOn == today and startsOn <= today (waiting for sweep), no van.
    DependentModel endsTodayDep = createDependent(secondLink.getClient(), "EndsToday");
    ContractModel signedEndsToday =
        newContract(secondLink, ContractStatus.SIGNED, newItem(endsTodayDep, RouteLeg.OUTBOUND));
    signedEndsToday.setStartsOn(today.minusDays(1));
    signedEndsToday.setEndsOn(today);
    contracts.save(signedEndsToday);

    // Excluded: SIGNED already past endsOn, soft-deleted SIGNED, CANCELLED, AWAITING_SIGNATURES,
    // ENDED, and SUSPENDED.
    DependentModel expiredSignedDep = createDependent(secondLink.getClient(), "ExpiredSigned");
    ContractModel expiredSigned =
        newContract(
            secondLink, ContractStatus.SIGNED, newItem(expiredSignedDep, RouteLeg.OUTBOUND));
    expiredSigned.setStartsOn(today.minusMonths(6));
    expiredSigned.setEndsOn(today.minusDays(1));
    contracts.save(expiredSigned);

    DependentModel deletedSignedDep = createDependent(secondLink.getClient(), "DeletedSigned");
    ContractModel deletedSigned =
        newContract(
            secondLink, ContractStatus.SIGNED, newItem(deletedSignedDep, RouteLeg.OUTBOUND));
    deletedSigned.setStartsOn(feb2027);
    deletedSigned.setEndsOn(LocalDate.of(2027, 12, 15));
    contracts.delete(contracts.save(deletedSigned));

    DependentModel cancelledDep = createDependent(secondLink.getClient(), "Cancelled");
    ContractModel cancelled =
        newContract(secondLink, ContractStatus.CANCELLED, newItem(cancelledDep, RouteLeg.OUTBOUND));
    cancelled.setStartsOn(feb2027);
    cancelled.setEndsOn(LocalDate.of(2027, 12, 15));
    contracts.save(cancelled);

    DependentModel awaitingDep = createDependent(secondLink.getClient(), "Awaiting");
    ContractModel awaiting =
        newContract(
            secondLink,
            ContractStatus.AWAITING_SIGNATURES,
            newItem(awaitingDep, RouteLeg.OUTBOUND));
    awaiting.setStartsOn(feb2027);
    awaiting.setEndsOn(LocalDate.of(2027, 12, 15));
    contracts.save(awaiting);

    DependentModel endedDep = createDependent(secondLink.getClient(), "Ended");
    ContractModel ended =
        newContract(secondLink, ContractStatus.ENDED, newItem(endedDep, RouteLeg.OUTBOUND));
    ended.setStartsOn(today.minusMonths(2));
    ended.setEndsOn(today.plusMonths(2));
    contracts.save(ended);

    DependentModel suspendedDep = createDependent(secondLink.getClient(), "Suspended");
    ContractModel suspended =
        newContract(secondLink, ContractStatus.SUSPENDED, newItem(suspendedDep, RouteLeg.OUTBOUND));
    suspended.setStartsOn(today.minusMonths(2));
    suspended.setEndsOn(today.plusMonths(2));
    contracts.save(suspended);

    assertThat(items.findStudentsOfDriver(driverId(), null, today))
        .extracting(row -> row.dependentName(), row -> row.startsOn(), row -> row.vehicleId())
        .containsExactlyInAnyOrder(
            tuple("Lucas", today.minusMonths(2), vanA),
            tuple("Pedro", feb2027, vanB),
            tuple("EndsToday", today.minusDays(1), null));

    assertThat(items.findStudentsOfDriver(driverId(), vanB, today))
        .extracting(row -> row.dependentName(), row -> row.startsOn())
        .containsExactlyInAnyOrder(tuple("Pedro", feb2027), tuple("EndsToday", today.minusDays(1)));
  }

  @Test
  void countsEachActiveDependentOncePerShiftAcrossWeekdaysAndLegs() {
    contracts.save(
        newContract(
            link,
            ContractStatus.ACTIVE,
            newItemOnShifts(lucas, OperationShift.MORNING, OperationShift.AFTERNOON),
            newItemOnShifts(ana, OperationShift.MORNING)));

    assertThat(items.countPassengersByShift(driverId(), null, MONDAY_IN_TERM, RIDING))
        .extracting(count -> count.shift(), count -> count.passengers())
        .containsExactlyInAnyOrder(
            tuple(OperationShift.MORNING, 2L), tuple(OperationShift.AFTERNOON, 1L));
    assertThat(items.countDependents(driverId(), null, MONDAY_IN_TERM, RIDING)).isEqualTo(2);
  }

  @Test
  void leavesContractsThatAreNotActiveOrOutOfTermOutOfTheOccupancy() {
    contracts.save(newContract(link, ContractStatus.SIGNED, newItem(lucas, RouteLeg.OUTBOUND)));
    contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(ana, RouteLeg.OUTBOUND)));

    LocalDate beforeTerm = STARTS_ON.minusDays(1);

    assertThat(items.countPassengersByShift(driverId(), null, beforeTerm, RIDING)).isEmpty();
    assertThat(items.countDependents(driverId(), null, beforeTerm, RIDING)).isZero();
    assertThat(items.countPassengersByShift(driverId(), null, MONDAY_IN_TERM, RIDING))
        .extracting(count -> count.passengers())
        .containsExactly(1L);
  }

  @Test
  void aContractAwaitingSignaturesOrSignedHoldsItsSeatFromItsStartDate() {
    DependentModel bia = createDependent(client, "Bia");
    contracts.save(
        newContract(link, ContractStatus.AWAITING_SIGNATURES, newItem(lucas, RouteLeg.OUTBOUND)));
    contracts.save(newContract(link, ContractStatus.SIGNED, newItem(ana, RouteLeg.OUTBOUND)));
    contracts.save(newContract(link, ContractStatus.CANCELLED, newItem(bia, RouteLeg.OUTBOUND)));

    assertThat(items.countPassengersByShift(driverId(), null, STARTS_ON.minusDays(1), SEAT_HOLDING))
        .isEmpty();
    assertThat(items.countPassengersByShift(driverId(), null, STARTS_ON, SEAT_HOLDING))
        .extracting(count -> count.shift(), count -> count.passengers())
        .containsExactly(tuple(OperationShift.MORNING, 2L));
    assertThat(items.countPassengersByShift(driverId(), null, STARTS_ON, RIDING)).isEmpty();
  }

  @Test
  void aSuspendedContractKeepsItsSeatOnTheChosenDay() {
    contracts.save(newContract(link, ContractStatus.SUSPENDED, newItem(lucas, RouteLeg.OUTBOUND)));

    assertThat(items.countPassengersByShift(driverId(), null, MONDAY_IN_TERM, SEAT_HOLDING))
        .extracting(count -> count.shift(), count -> count.passengers())
        .containsExactly(tuple(OperationShift.MORNING, 1L));
    assertThat(items.countDependents(driverId(), null, MONDAY_IN_TERM, SEAT_HOLDING)).isEqualTo(1);
  }

  @Test
  void aMergedPassengerWhoseDependentHoldsASeatByContractCountsOnce() {
    contracts.save(newContract(link, ContractStatus.SIGNED, newItem(lucas, RouteLeg.OUTBOUND)));
    unlinkedPassengers.save(newMergedPassenger(lucas));

    assertThat(
            unlinkedPassengers.countPassengersByShift(
                driverId(), null, MONDAY_IN_TERM, SEAT_HOLDING))
        .isEmpty();
    assertThat(unlinkedPassengers.countPassengersByShift(driverId(), null, MONDAY_IN_TERM, RIDING))
        .extracting(count -> count.passengers())
        .containsExactly(1L);
    assertThat(unlinkedPassengers.countStudents(driverId(), null, MONDAY_IN_TERM, SEAT_HOLDING))
        .isZero();
    assertThat(
            unlinkedPassengers.countMergedStudents(driverId(), null, MONDAY_IN_TERM, SEAT_HOLDING))
        .isZero();
    assertThat(unlinkedPassengers.countStudents(driverId(), null, MONDAY_IN_TERM, RIDING))
        .isEqualTo(1);
  }

  @Test
  void anotherDriversContractsDoNotCountInTheOccupancy() {
    contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND)));
    DriverModel otherDriver = createDriver("other@vanep.com", "52998224725");

    assertThat(items.countPassengersByShift(otherDriver.getId(), null, MONDAY_IN_TERM, RIDING))
        .isEmpty();
    assertThat(items.countDependents(otherDriver.getId(), null, MONDAY_IN_TERM, RIDING)).isZero();
  }

  @Test
  void countsTheOccupancyInOneStatementWhateverTheNumberOfPassengers() {
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(lucas, RouteLeg.OUTBOUND)));
    long withOne =
        counter.countStatements(
            () -> items.countPassengersByShift(driverId(), null, MONDAY_IN_TERM, RIDING));

    contracts.save(newContract(link, ContractStatus.ACTIVE, newItem(ana, RouteLeg.RETURN)));
    long withTwo =
        counter.countStatements(
            () -> items.countPassengersByShift(driverId(), null, MONDAY_IN_TERM, RIDING));

    assertThat(withOne).isEqualTo(1);
    assertThat(withTwo).isEqualTo(1);
  }

  private ContractItemModel newItemOnShifts(DependentModel dependent, OperationShift... shifts) {
    ContractItemModel item = newItem(dependent, RouteLeg.OUTBOUND);
    ScheduleModel schedule = new ScheduleModel();
    for (OperationShift shift : shifts) {
      for (DayOfWeek weekday : List.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY)) {
        for (RouteLeg leg : RouteLeg.values()) {
          ScheduleSlotModel slot = new ScheduleSlotModel();
          slot.setWeekday(weekday);
          slot.setLeg(leg);
          slot.setShift(shift);
          slot.setPickupTime(LocalTime.of(7, 0));
          schedule.addSlot(slot);
        }
      }
    }
    item.setSchedule(schedule);
    return item;
  }

  private List<RoutePassengerDTO> findMondayMorningPassengers(LocalDate serviceDate) {
    return items.findRoutePassengers(
        driverId(), serviceDate, DayOfWeek.MONDAY, OperationShift.MORNING);
  }

  private UnlinkedPassengerModel newMergedPassenger(DependentModel dependent) {
    AddressModel address = new AddressModel();
    address.setCity(city);
    address.setStreet("Rua A");
    address.setNumber("10");
    UnlinkedPassengerModel passenger = new UnlinkedPassengerModel();
    passenger.setDriver(link.getDriver());
    passenger.setName(dependent.getName());
    passenger.setSchool(school);
    passenger.setSchoolShift(SchoolShift.MORNING);
    passenger.setAddress(addresses.save(address));
    passenger.setSchedule(mondaySchedule(RouteLeg.OUTBOUND));
    passenger.setDependentId(dependent.getId());
    return passenger;
  }

  private Long driverId() {
    return link.getDriver().getId();
  }

  private Long scheduleIdOf(ContractModel contract) {
    return contract.getItems().iterator().next().getSchedule().getId();
  }

  private ContractModel newContract(
      ClientDriverModel owner, ContractStatus status, ContractItemModel... contractItems) {
    ContractModel contract = new ContractModel();
    contract.setClientDriver(owner);
    contract.setStatus(status);
    contract.setStartsOn(STARTS_ON);
    contract.setEndsOn(STARTS_ON.plusMonths(10));
    contract.setTotalAmount(new BigDecimal("4200.00"));
    contract.setInstallments(12);
    contract.setDueDay(5);
    for (ContractItemModel item : contractItems) {
      contract.addItem(item);
    }
    return contract;
  }

  private long countItemReads(SqlStatementCounter counter) {
    return counter.countStatements(
        () ->
            transactions.execute(
                status -> {
                  status.setRollbackOnly();
                  List<Long> contractIds =
                      contracts.findByClientDriverId(link.getId()).stream()
                          .map(contract -> contract.getId())
                          .toList();
                  items
                      .findByContractIdIn(contractIds)
                      .forEach(
                          item -> {
                            item.getSnapshot().dependent().name();
                            item.getSchedule().getSlots().size();
                          });
                  return null;
                }));
  }

  private VehicleModel createVehicle(String plate) {
    VehicleModel vehicle = new VehicleModel();
    vehicle.setDriver(link.getDriver());
    vehicle.setPlate(plate);
    vehicle.setBrand("Mercedes");
    vehicle.setModel("Sprinter");
    vehicle.setManufactureYear(2022);
    vehicle.setColor("Branca");
    vehicle.setCapacity(15);
    return vehicles.save(vehicle);
  }

  private void saveWithVehicle(ContractModel contract, Long vehicleId) {
    contract.setVehicleId(vehicleId);
    contracts.save(contract);
  }

  private ContractItemModel newItem(DependentModel dependent, RouteLeg leg) {
    return newItem(dependent, leg, school, city);
  }

  private ContractItemModel newItem(
      DependentModel dependent, RouteLeg leg, SchoolModel itemSchool, CityModel pickupCity) {
    ContractItemModel item = new ContractItemModel();
    item.setDependentId(dependent.getId());
    item.setSchoolId(itemSchool.getId());
    item.setPickupCityId(pickupCity.getId());
    item.setSnapshot(
        new ContractItemModel.Snapshot(
            ContractItemModel.Snapshot.CURRENT_VERSION,
            new ContractItemModel.Snapshot.Dependent(dependent.getName(), null),
            new ContractItemModel.Snapshot.School(itemSchool.getName()),
            new ContractItemModel.Snapshot.Pickup(pickupCity.getName(), "SP")));
    item.setPickupZipCode("13015904");
    item.setPickupStreet("Rua A");
    item.setPickupNumber("10");
    item.setSchedule(mondaySchedule(leg));
    return item;
  }

  private ScheduleModel mondaySchedule(RouteLeg leg) {
    ScheduleSlotModel slot = new ScheduleSlotModel();
    slot.setWeekday(DayOfWeek.MONDAY);
    slot.setLeg(leg);
    slot.setShift(leg == RouteLeg.OUTBOUND ? OperationShift.MORNING : OperationShift.AFTERNOON);
    slot.setPickupTime(leg == RouteLeg.OUTBOUND ? LocalTime.of(6, 40) : LocalTime.of(17, 0));
    ScheduleModel schedule = new ScheduleModel();
    schedule.addSlot(slot);
    return schedule;
  }

  private DependentModel createDependent(ClientModel client, String name) {
    DependentModel dependent = new DependentModel();
    dependent.setClientId(client.getId());
    dependent.setName(name);
    return dependents.save(dependent);
  }

  private ClientDriverModel createLink(ClientModel client, DriverModel driver) {
    ClientDriverModel model = new ClientDriverModel();
    model.setClient(client);
    model.setDriver(driver);
    model.setOrigin(LinkOrigin.CLIENT_SEARCH);
    return links.save(model);
  }

  private ClientModel createClient(String email, String document) {
    ClientModel client = new ClientModel();
    client.setUser(createUser(UserType.CLIENT, email, document));
    return clients.save(client);
  }

  private DriverModel createDriver(String email, String document) {
    DriverModel driver = new DriverModel();
    driver.setUser(createUser(UserType.DRIVER, email, document));
    driver.setDisplayName(driver.getUser().getName());
    return drivers.save(driver);
  }

  private UserModel createUser(UserType type, String email, String document) {
    UserModel user = new UserModel();
    user.setType(type);
    user.setName("User");
    user.setEmail(email);
    user.setDocument(document);
    user.setVerified(true);
    user.setTermsAcceptedAt(Instant.now());
    return users.save(user);
  }

  private SchoolModel createSchool() {
    return createSchool("Escola Municipal", city);
  }

  private SchoolModel createSchool(String name, CityModel schoolCity) {
    SchoolModel model = new SchoolModel();
    model.setName(name);
    model.setCity(schoolCity);
    return schools.save(model);
  }

  private CityModel createCityInState(StateModel state, String name) {
    CityModel model = new CityModel();
    model.setState(state);
    model.setName(name);
    return cities.save(model);
  }

  private CityModel createCity() {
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
    state = states.save(state);

    CityModel model = new CityModel();
    model.setState(state);
    model.setName("Campinas");
    return cities.save(model);
  }

  private Integer countSoftDeleted(String table) {
    return jdbc.queryForObject(
        "select count(*) from " + table + " where deleted_at is not null", Integer.class);
  }
}
