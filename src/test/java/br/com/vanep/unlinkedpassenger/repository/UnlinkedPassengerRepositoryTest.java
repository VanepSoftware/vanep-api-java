package br.com.vanep.unlinkedpassenger.repository;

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
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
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
import br.com.vanep.schedule.repository.ScheduleRepository;
import br.com.vanep.school.model.SchoolModel;
import br.com.vanep.school.repository.SchoolRepository;
import br.com.vanep.shared.SqlStatementCounter;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.shared.enums.SchoolShift;
import br.com.vanep.state.model.StateModel;
import br.com.vanep.state.repository.StateRepository;
import br.com.vanep.unlinkedpassenger.model.UnlinkedPassengerModel;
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

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class UnlinkedPassengerRepositoryTest {

  private static final LocalDate TODAY = LocalDate.of(2026, 11, 15);
  private static final List<ContractStatus> RIDING = List.of(ContractStatus.ACTIVE);

  @Autowired private UnlinkedPassengerRepository passengers;
  @Autowired private ScheduleRepository schedules;
  @Autowired private DriverRepository drivers;
  @Autowired private ClientRepository clients;
  @Autowired private ClientDriverRepository links;
  @Autowired private DependentRepository dependents;
  @Autowired private ContractRepository contracts;
  @Autowired private VehicleRepository vehicles;
  @Autowired private UserRepository users;
  @Autowired private SchoolRepository schools;
  @Autowired private AddressRepository addresses;
  @Autowired private CityRepository cities;
  @Autowired private StateRepository states;
  @Autowired private CountryRepository countries;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private EntityManagerFactory entityManagerFactory;

  private DriverModel driver;
  private DriverModel otherDriver;
  private CityModel city;
  private SchoolModel school;

  @BeforeEach
  void setUp() {
    city = createCity();
    school = createSchool();
    driver = createDriver("driver@vanep.com", "11144477735");
    otherDriver = createDriver("other@vanep.com", "52998224725");
  }

  @Test
  void listsOnlyTheDriversOwnPassengersWithSchoolAddressAndSlotsLoaded() {
    passengers.save(newPassenger(driver, "Lucas", "Rua A"));
    passengers.save(newPassenger(otherDriver, "Ana", "Rua B"));

    List<UnlinkedPassengerModel> found = passengers.findByDriverId(driver.getId());

    assertThat(found).hasSize(1);
    UnlinkedPassengerModel lucas = found.getFirst();
    assertThat(lucas.getName()).isEqualTo("Lucas");
    assertThat(lucas.getSchoolShift()).isEqualTo(SchoolShift.FULLTIME);
    assertThat(lucas.getSchool().getName()).isEqualTo("Escola Municipal");
    assertThat(lucas.getAddress().getStreet()).isEqualTo("Rua A");
    assertThat(lucas.getSchedule().getSlots())
        .extracting(slot -> slot.getLeg())
        .containsExactlyInAnyOrder(RouteLeg.OUTBOUND, RouteLeg.RETURN);
  }

  @Test
  void findsAPassengerByTokenOnlyWithinItsDriver() {
    UnlinkedPassengerModel saved = passengers.save(newPassenger(driver, "Lucas", "Rua A"));

    assertThat(passengers.findByTokenAndDriverId(saved.getToken(), driver.getId()))
        .get()
        .extracting(passenger -> passenger.getSchedule().getSlots().size())
        .isEqualTo(2);
    assertThat(passengers.findByTokenAndDriverId(saved.getToken(), otherDriver.getId())).isEmpty();
  }

  @Test
  void generatesOpaqueTokenOnPersist() {
    UnlinkedPassengerModel saved = passengers.save(newPassenger(driver, "Lucas", "Rua A"));

    assertThat(saved.getToken()).isNotBlank().doesNotContain("-");
  }

  @Test
  void softDeleteHidesThePassengerAndItsScheduleButKeepsTheRows() {
    UnlinkedPassengerModel saved = passengers.save(newPassenger(driver, "Lucas", "Rua A"));
    Long scheduleId = saved.getSchedule().getId();

    passengers.delete(saved);

    assertThat(passengers.findByDriverId(driver.getId())).isEmpty();
    assertThat(passengers.findByTokenAndDriverId(saved.getToken(), driver.getId())).isEmpty();
    assertThat(schedules.findWithSlotsById(scheduleId)).isEmpty();
    assertThat(countSoftDeleted("unlinked_passenger")).isEqualTo(1);
    assertThat(countSoftDeleted("schedule")).isEqualTo(1);
    assertThat(countSoftDeleted("schedule_slot")).isEqualTo(2);
  }

  @Test
  void findsTheRoutePassengersOfTheDriverWithTheirPickupAddress() {
    UnlinkedPassengerModel lucas = passengers.save(newPassenger(driver, "Lucas", "Rua A"));
    passengers.save(newPassenger(otherDriver, "Ana", "Rua B"));

    List<RoutePassengerDTO> found =
        passengers.findRoutePassengers(
            driver.getId(), TODAY, DayOfWeek.MONDAY, OperationShift.MORNING);

    assertThat(found)
        .singleElement()
        .satisfies(
            passenger -> {
              assertThat(passenger.source()).isEqualTo(PassengerSource.UNLINKED_PASSENGER);
              assertThat(passenger.token()).isEqualTo(lucas.getToken());
              assertThat(passenger.name()).isEqualTo("Lucas");
              assertThat(passenger.schoolName()).isEqualTo("Escola Municipal");
              assertThat(passenger.leg()).isEqualTo(RouteLeg.OUTBOUND);
              assertThat(passenger.pickupTime()).isEqualTo(LocalTime.of(6, 40));
              assertThat(passenger.pickupStreet()).isEqualTo("Rua A");
              assertThat(passenger.pickupCityToken()).isEqualTo(city.getToken());
            });
  }

  @Test
  void anotherShiftOrWeekdayReturnsNoRoutePassenger() {
    passengers.save(newPassenger(driver, "Lucas", "Rua A"));

    assertThat(
            passengers.findRoutePassengers(
                driver.getId(), TODAY, DayOfWeek.MONDAY, OperationShift.NIGHT))
        .isEmpty();
    assertThat(
            passengers.findRoutePassengers(
                driver.getId(), TODAY, DayOfWeek.TUESDAY, OperationShift.MORNING))
        .isEmpty();
  }

  @Test
  void aDeletedPassengerIsNotARoutePassenger() {
    passengers.delete(passengers.save(newPassenger(driver, "Lucas", "Rua A")));

    assertThat(
            passengers.findRoutePassengers(
                driver.getId(), TODAY, DayOfWeek.MONDAY, OperationShift.MORNING))
        .isEmpty();
  }

  @Test
  void findsTheRoutePassengersInOneStatementWhateverTheirNumber() {
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    passengers.save(newPassenger(driver, "Lucas", "Rua A"));
    long withOne = counter.countStatements(() -> findMondayMorningPassengers());

    passengers.save(newPassenger(driver, "Ana", "Rua B"));
    passengers.save(newPassenger(driver, "Bia", "Rua C"));
    long withThree = counter.countStatements(() -> findMondayMorningPassengers());

    assertThat(findMondayMorningPassengers()).hasSize(3);
    assertThat(withOne).isEqualTo(1);
    assertThat(withThree).isEqualTo(1);
  }

  @Test
  void countsTheDriversOwnPassengersOncePerShift() {
    passengers.save(newPassenger(driver, "Lucas", "Rua A"));
    passengers.save(newPassenger(driver, "Ana", "Rua B"));
    passengers.save(newPassenger(otherDriver, "Bia", "Rua C"));
    passengers.delete(passengers.save(newPassenger(driver, "Caio", "Rua D")));

    assertThat(passengers.countPassengersByShift(driver.getId(), null, TODAY, RIDING))
        .extracting(count -> count.shift(), count -> count.passengers())
        .containsExactlyInAnyOrder(
            tuple(OperationShift.MORNING, 2L), tuple(OperationShift.AFTERNOON, 2L));
    assertThat(
            passengers.countStudents(driver.getId(), null, TODAY, List.of(ContractStatus.ACTIVE)))
        .isEqualTo(2);
  }

  @Test
  void countsThePassengersPerShiftInOneStatementWhateverTheirNumber() {
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    passengers.save(newPassenger(driver, "Lucas", "Rua A"));
    long withOne =
        counter.countStatements(
            () -> passengers.countPassengersByShift(driver.getId(), null, TODAY, RIDING));

    passengers.save(newPassenger(driver, "Ana", "Rua B"));
    long withTwo =
        counter.countStatements(
            () -> passengers.countPassengersByShift(driver.getId(), null, TODAY, RIDING));

    assertThat(withOne).isEqualTo(1);
    assertThat(withTwo).isEqualTo(1);
  }

  @Test
  void aVanIsInUseWhileOneOfItsPassengersRemains() {
    Long van = createVehicle(driver, "VANA001").getId();
    Long otherVan = createVehicle(driver, "VANB001").getId();
    UnlinkedPassengerModel lucas = newPassenger(driver, "Lucas", "Rua A");
    lucas.setVehicleId(van);
    lucas = passengers.save(lucas);

    assertThat(passengers.existsByVehicleId(van)).isTrue();
    assertThat(passengers.existsByVehicleId(otherVan)).isFalse();

    passengers.delete(lucas);

    assertThat(passengers.existsByVehicleId(van)).isFalse();
  }

  @Test
  void hidesMergedUnlinkedPassengerForNonExpiredSignedContractAndRespectsVehicleFilter() {
    ClientModel client = createClient("client@vanep.com", "39053344705");
    ClientDriverModel link = createLink(client, driver);
    VehicleModel vanA = createVehicle(driver, "VANA001");
    VehicleModel vanB = createVehicle(driver, "VANB001");

    DependentModel hiddenFuture = createDependent(client, "HiddenFuture");
    DependentModel hiddenEndsToday = createDependent(client, "HiddenEndsToday");
    DependentModel expiredSigned = createDependent(client, "ExpiredSigned");
    DependentModel cancelledSigned = createDependent(client, "CancelledSigned");
    DependentModel deletedSigned = createDependent(client, "DeletedSigned");
    DependentModel otherVanSigned = createDependent(client, "OtherVanSigned");

    saveMergedPassenger("HiddenFuture", hiddenFuture.getId(), vanA.getId());
    saveMergedPassenger("HiddenEndsToday", hiddenEndsToday.getId(), null);
    saveMergedPassenger("ExpiredSigned", expiredSigned.getId(), null);
    saveMergedPassenger("CancelledSigned", cancelledSigned.getId(), null);
    saveMergedPassenger("DeletedSigned", deletedSigned.getId(), null);
    saveMergedPassenger("OtherVanSigned", otherVanSigned.getId(), vanA.getId());

    saveContract(
        link,
        ContractStatus.SIGNED,
        hiddenFuture,
        TODAY.plusDays(10),
        TODAY.plusMonths(6),
        vanA.getId());
    saveContract(link, ContractStatus.SIGNED, hiddenEndsToday, TODAY.minusDays(5), TODAY, null);
    saveContract(
        link, ContractStatus.SIGNED, expiredSigned, TODAY.minusMonths(2), TODAY.minusDays(1), null);
    saveContract(
        link,
        ContractStatus.CANCELLED,
        cancelledSigned,
        TODAY.plusDays(10),
        TODAY.plusMonths(6),
        null);
    ContractModel softDeleted =
        saveContract(
            link,
            ContractStatus.SIGNED,
            deletedSigned,
            TODAY.plusDays(10),
            TODAY.plusMonths(6),
            null);
    contracts.delete(softDeleted);
    saveContract(
        link,
        ContractStatus.SIGNED,
        otherVanSigned,
        TODAY.plusDays(10),
        TODAY.plusMonths(6),
        vanB.getId());

    // Without vehicle filter: all non-expired active SIGNED contracts hide their merged row.
    assertThat(passengers.findStudentsOfDriver(driver.getId(), null, TODAY))
        .extracting(row -> row.name())
        .containsExactlyInAnyOrder("ExpiredSigned", "CancelledSigned", "DeletedSigned");

    // Filtering by vanA: OtherVanSigned's SIGNED contract is on active vanB, so it is NOT shown
    // as a contract row on vanA and its merged unlinked passenger on vanA stays visible.
    assertThat(passengers.findStudentsOfDriver(driver.getId(), vanA.getId(), TODAY))
        .extracting(row -> row.name())
        .containsExactlyInAnyOrder(
            "ExpiredSigned", "CancelledSigned", "DeletedSigned", "OtherVanSigned");

    // Filtering by vanB: OtherVanSigned appears as a contract row on vanB, so unlinked stays out.
    assertThat(passengers.findStudentsOfDriver(driver.getId(), vanB.getId(), TODAY))
        .extracting(row -> row.name())
        .containsExactlyInAnyOrder("ExpiredSigned", "CancelledSigned", "DeletedSigned");
  }

  private void saveMergedPassenger(String name, Long dependentId, Long vehicleId) {
    UnlinkedPassengerModel passenger = newPassenger(driver, name, "Rua " + name);
    passenger.setDependentId(dependentId);
    passenger.setVehicleId(vehicleId);
    passengers.save(passenger);
  }

  private ContractModel saveContract(
      ClientDriverModel link,
      ContractStatus status,
      DependentModel dependent,
      LocalDate startsOn,
      LocalDate endsOn,
      Long vehicleId) {
    ContractModel contract = new ContractModel();
    contract.setClientDriver(link);
    contract.setStatus(status);
    contract.setStartsOn(startsOn);
    contract.setEndsOn(endsOn);
    contract.setVehicleId(vehicleId);
    contract.setTotalAmount(new BigDecimal("4200.00"));
    contract.setInstallments(12);
    contract.setDueDay(5);

    ContractItemModel item = new ContractItemModel();
    item.setDependentId(dependent.getId());
    item.setSchoolId(school.getId());
    item.setPickupCityId(city.getId());
    item.setPickupZipCode("13015904");
    item.setPickupStreet("Rua A");
    item.setPickupNumber("10");
    item.setSnapshot(
        new ContractItemModel.Snapshot(
            ContractItemModel.Snapshot.CURRENT_VERSION,
            new ContractItemModel.Snapshot.Dependent(dependent.getName(), null),
            new ContractItemModel.Snapshot.School(school.getName()),
            new ContractItemModel.Snapshot.Pickup(city.getName(), "SP")));
    item.setSchedule(fullTimeMonday());
    contract.addItem(item);
    return contracts.save(contract);
  }

  private ClientModel createClient(String email, String document) {
    UserModel user = new UserModel();
    user.setType(UserType.CLIENT);
    user.setName("Client");
    user.setEmail(email);
    user.setDocument(document);
    user.setVerified(true);
    user.setTermsAcceptedAt(Instant.now());
    user = users.save(user);

    ClientModel model = new ClientModel();
    model.setUser(user);
    return clients.save(model);
  }

  private ClientDriverModel createLink(ClientModel client, DriverModel owner) {
    ClientDriverModel model = new ClientDriverModel();
    model.setClient(client);
    model.setDriver(owner);
    model.setOrigin(LinkOrigin.CLIENT_SEARCH);
    return links.save(model);
  }

  private DependentModel createDependent(ClientModel client, String name) {
    DependentModel dependent = new DependentModel();
    dependent.setClientId(client.getId());
    dependent.setName(name);
    return dependents.save(dependent);
  }

  private VehicleModel createVehicle(DriverModel owner, String plate) {
    VehicleModel vehicle = new VehicleModel();
    vehicle.setDriver(owner);
    vehicle.setPlate(plate);
    vehicle.setBrand("Mercedes");
    vehicle.setModel("Sprinter");
    vehicle.setManufactureYear(2022);
    vehicle.setColor("Branca");
    vehicle.setCapacity(15);
    return vehicles.save(vehicle);
  }

  private List<RoutePassengerDTO> findMondayMorningPassengers() {
    return passengers.findRoutePassengers(
        driver.getId(), TODAY, DayOfWeek.MONDAY, OperationShift.MORNING);
  }

  private UnlinkedPassengerModel newPassenger(DriverModel owner, String name, String street) {
    UnlinkedPassengerModel passenger = new UnlinkedPassengerModel();
    passenger.setDriver(owner);
    passenger.setName(name);
    passenger.setSchool(school);
    passenger.setSchoolShift(SchoolShift.FULLTIME);
    passenger.setAddress(createAddress(street));
    passenger.setNotes("Sits in the front row");
    passenger.setSchedule(fullTimeMonday());
    return passenger;
  }

  private ScheduleModel fullTimeMonday() {
    ScheduleModel schedule = new ScheduleModel();
    schedule.addSlot(slot(RouteLeg.OUTBOUND, OperationShift.MORNING, LocalTime.of(6, 40)));
    schedule.addSlot(slot(RouteLeg.RETURN, OperationShift.AFTERNOON, LocalTime.of(17, 0)));
    return schedule;
  }

  private ScheduleSlotModel slot(RouteLeg leg, OperationShift shift, LocalTime pickupTime) {
    ScheduleSlotModel slot = new ScheduleSlotModel();
    slot.setWeekday(DayOfWeek.MONDAY);
    slot.setLeg(leg);
    slot.setShift(shift);
    slot.setPickupTime(pickupTime);
    return slot;
  }

  private AddressModel createAddress(String street) {
    AddressModel address = new AddressModel();
    address.setCity(city);
    address.setStreet(street);
    address.setNumber("10");
    return addresses.save(address);
  }

  private SchoolModel createSchool() {
    SchoolModel model = new SchoolModel();
    model.setName("Escola Municipal");
    model.setCity(city);
    return schools.save(model);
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

  private DriverModel createDriver(String email, String document) {
    UserModel user = new UserModel();
    user.setType(UserType.DRIVER);
    user.setName("Driver");
    user.setEmail(email);
    user.setDocument(document);
    user.setVerified(true);
    user.setTermsAcceptedAt(Instant.now());
    user = users.save(user);

    DriverModel model = new DriverModel();
    model.setUser(user);
    model.setDisplayName(model.getUser().getName());
    return drivers.save(model);
  }

  private Integer countSoftDeleted(String table) {
    return jdbc.queryForObject(
        "select count(*) from " + table + " where deleted_at is not null", Integer.class);
  }
}
