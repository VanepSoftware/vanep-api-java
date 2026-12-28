package br.com.vanep.contract.service;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.address.model.AddressModel;
import br.com.vanep.address.repository.AddressRepository;
import br.com.vanep.city.model.CityModel;
import br.com.vanep.city.repository.CityRepository;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.enums.LinkOrigin;
import br.com.vanep.clientdriver.enums.RelationshipStatus;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.event.ContractTermEvent;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.country.model.CountryModel;
import br.com.vanep.country.repository.CountryRepository;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.routepassenger.service.RoutePassengerQueryService;
import br.com.vanep.schedule.model.ScheduleModel;
import br.com.vanep.schedule.model.ScheduleSlotModel;
import br.com.vanep.school.model.SchoolModel;
import br.com.vanep.school.repository.SchoolRepository;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.shared.enums.SchoolShift;
import br.com.vanep.state.model.StateModel;
import br.com.vanep.state.repository.StateRepository;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.unlinkedpassenger.model.UnlinkedPassengerModel;
import br.com.vanep.unlinkedpassenger.repository.UnlinkedPassengerRepository;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.context.jdbc.Sql;

@SpringBootTest
@ActiveProfiles("test")
@RecordApplicationEvents
@ExtendWith(OutputCaptureExtension.class)
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class ContractTermServiceTest {

  @Autowired private ContractTermService termService;
  @Autowired private ContractRepository contracts;
  @Autowired private ClientDriverRepository links;
  @Autowired private ClientRepository clients;
  @Autowired private DriverRepository drivers;
  @Autowired private UserRepository users;
  @Autowired private DependentRepository dependents;
  @Autowired private SchoolRepository schools;
  @Autowired private CityRepository cities;
  @Autowired private StateRepository states;
  @Autowired private CountryRepository countries;
  @Autowired private AddressRepository addresses;
  @Autowired private UnlinkedPassengerRepository unlinkedPassengers;
  @Autowired private RoutePassengerQueryService routePassengers;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private ApplicationEvents applicationEvents;

  private LocalDate today;
  private CityModel city;
  private SchoolModel school;
  private ClientModel ana;
  private DriverModel carlos;
  private ClientDriverModel link;
  private DependentModel pedro;

  @BeforeEach
  void setUp() {
    today = LocalDate.now(TripService.SERVICE_ZONE);
    city = createCity();
    school = createSchool();
    ana = createClient("ana@vanep.com", "11144477735");
    carlos = createDriver("carlos@vanep.com", "52998224725");
    link = createLink(ana, carlos, RelationshipStatus.ACTIVE);
    pedro = createDependent(ana, "Pedro Souza");
  }

  @Test
  void
      activatesSignedContractOnStartDatePuttingDependentOnRouteRetiringMergedPassengerAndPublishingStarted() {
    ContractModel dueToday =
        saveContract(
            link, ContractStatus.SIGNED, today, today.plusMonths(6), pedro, today.getDayOfWeek());
    saveMergedUnlinkedPassenger(carlos, pedro);

    int activated = termService.activateDue(today, 50);

    assertThat(activated).isEqualTo(1);
    assertThat(statusOf(dueToday.getToken())).isEqualTo(ContractStatus.ACTIVE);
    assertThat(routePassengers.findPassengers(carlos, today, OperationShift.MORNING))
        .extracting(passenger -> passenger.name())
        .containsExactly("Pedro Souza");
    assertThat(
            unlinkedPassengers.findByDriverIdAndDependentIdIn(
                carlos.getId(), List.of(pedro.getId())))
        .isEmpty();
    assertThat(applicationEvents.stream(ContractTermEvent.Started.class).toList())
        .containsExactly(new ContractTermEvent.Started(dueToday.getToken()));
  }

  @Test
  void doesNotActivateBeforeStartDateAndDoesNotPublishStartedForLateActivation() {
    ContractModel future =
        saveContract(
            link,
            ContractStatus.SIGNED,
            today.plusDays(1),
            today.plusMonths(6),
            pedro,
            DayOfWeek.MONDAY);
    ClientDriverModel secondLink =
        createLink(ana, createDriver("diego@vanep.com", "39053344705"), RelationshipStatus.ACTIVE);
    DependentModel clara = createDependent(ana, "Clara Souza");
    ContractModel late =
        saveContract(
            secondLink,
            ContractStatus.SIGNED,
            today.minusDays(2),
            today.plusMonths(6),
            clara,
            DayOfWeek.MONDAY);

    int activated = termService.activateDue(today, 50);

    assertThat(activated).isEqualTo(1);
    assertThat(statusOf(future.getToken())).isEqualTo(ContractStatus.SIGNED);
    assertThat(statusOf(late.getToken())).isEqualTo(ContractStatus.ACTIVE);
    assertThat(applicationEvents.stream(ContractTermEvent.Started.class).toList()).isEmpty();
  }

  @Test
  void endsActiveAndSuspendedContractsAfterEndDateAndKeepsLastDayActive() {
    ContractModel endedActive =
        saveContract(
            link,
            ContractStatus.ACTIVE,
            today.minusMonths(6),
            today.minusDays(1),
            pedro,
            DayOfWeek.MONDAY);

    ClientDriverModel secondLink =
        createLink(ana, createDriver("diego@vanep.com", "39053344705"), RelationshipStatus.ACTIVE);
    DependentModel clara = createDependent(ana, "Clara Souza");
    ContractModel endedSuspended =
        saveContract(
            secondLink,
            ContractStatus.SUSPENDED,
            today.minusMonths(6),
            today.minusDays(1),
            clara,
            DayOfWeek.MONDAY);

    ClientDriverModel thirdLink =
        createLink(ana, createDriver("fabio@vanep.com", "98765432100"), RelationshipStatus.ACTIVE);
    DependentModel lucas = createDependent(ana, "Lucas Souza");
    ContractModel lastDay =
        saveContract(
            thirdLink, ContractStatus.ACTIVE, today.minusMonths(6), today, lucas, DayOfWeek.MONDAY);

    ClientDriverModel fourthLink =
        createLink(
            ana, createDriver("gustavo@vanep.com", "86288366757"), RelationshipStatus.ACTIVE);
    DependentModel bia = createDependent(ana, "Bia Souza");
    ContractModel suspendedLastDay =
        saveContract(
            fourthLink,
            ContractStatus.SUSPENDED,
            today.minusMonths(6),
            today,
            bia,
            DayOfWeek.MONDAY);

    // A link that also has a future SIGNED contract stays ACTIVE when the old contract ends.
    saveContract(
        secondLink,
        ContractStatus.SIGNED,
        today.plusDays(10),
        today.plusMonths(6),
        clara,
        DayOfWeek.MONDAY);

    int ended = termService.endDue(today, 50);

    assertThat(ended).isEqualTo(2);
    assertThat(statusOf(endedActive.getToken())).isEqualTo(ContractStatus.ENDED);
    assertThat(statusOf(endedSuspended.getToken())).isEqualTo(ContractStatus.ENDED);
    assertThat(statusOf(lastDay.getToken())).isEqualTo(ContractStatus.ACTIVE);
    assertThat(statusOf(suspendedLastDay.getToken())).isEqualTo(ContractStatus.SUSPENDED);
    assertThat(linkStatusOf(link.getId())).isEqualTo(RelationshipStatus.INACTIVE);
    assertThat(linkStatusOf(secondLink.getId())).isEqualTo(RelationshipStatus.ACTIVE);
    assertThat(linkStatusOf(thirdLink.getId())).isEqualTo(RelationshipStatus.ACTIVE);
  }

  @Test
  void endingBeforeActivatingAllowsASucceedingContractOnTheSamePairToGoIntoForce() {
    ContractModel ending =
        saveContract(
            link,
            ContractStatus.ACTIVE,
            today.minusMonths(6),
            today.minusDays(1),
            pedro,
            DayOfWeek.MONDAY);
    ContractModel starting =
        saveContract(
            link, ContractStatus.SIGNED, today, today.plusMonths(6), pedro, DayOfWeek.MONDAY);

    assertThat(termService.endDue(today, 50)).isEqualTo(1);
    assertThat(termService.activateDue(today, 50)).isEqualTo(1);

    assertThat(statusOf(ending.getToken())).isEqualTo(ContractStatus.ENDED);
    assertThat(statusOf(starting.getToken())).isEqualTo(ContractStatus.ACTIVE);
    assertThat(linkStatusOf(link.getId())).isEqualTo(RelationshipStatus.ACTIVE);
    assertThat(applicationEvents.stream(ContractTermEvent.Started.class).toList())
        .containsExactly(new ContractTermEvent.Started(starting.getToken()));
  }

  @Test
  void aFailingContractLogsWarnStaysSignedAndDoesNotStopOtherDueContractsFromActivating(
      CapturedOutput output) {
    // Link already has an ACTIVE contract that has not ended yet -> second SIGNED contract on the
    // same link fails with contract.active_conflict.
    saveContract(
        link,
        ContractStatus.ACTIVE,
        today.minusMonths(2),
        today.plusMonths(2),
        pedro,
        DayOfWeek.MONDAY);
    ContractModel blocked =
        saveContract(
            link, ContractStatus.SIGNED, today, today.plusMonths(6), pedro, DayOfWeek.TUESDAY);

    ClientDriverModel secondLink =
        createLink(ana, createDriver("diego@vanep.com", "39053344705"), RelationshipStatus.ACTIVE);
    DependentModel clara = createDependent(ana, "Clara Souza");
    ContractModel healthy =
        saveContract(
            secondLink, ContractStatus.SIGNED, today, today.plusMonths(6), clara, DayOfWeek.MONDAY);

    int activated = termService.activateDue(today, 50);

    assertThat(activated).isEqualTo(1);
    assertThat(statusOf(blocked.getToken())).isEqualTo(ContractStatus.SIGNED);
    assertThat(statusOf(healthy.getToken())).isEqualTo(ContractStatus.ACTIVE);
    assertThat(output).contains("WARN", blocked.getToken(), "failed to activate");
    assertThat(applicationEvents.stream(ContractTermEvent.Started.class).toList())
        .containsExactly(new ContractTermEvent.Started(healthy.getToken()));
  }

  @Test
  void respectsTheBatchLimitAndCanAdvanceOnAnExplicitDate() {
    LocalDate nextMonth = today.plusMonths(1);
    ContractModel first =
        saveContract(
            link,
            ContractStatus.SIGNED,
            nextMonth,
            nextMonth.plusMonths(6),
            pedro,
            DayOfWeek.MONDAY);
    ClientDriverModel secondLink =
        createLink(ana, createDriver("diego@vanep.com", "39053344705"), RelationshipStatus.ACTIVE);
    DependentModel clara = createDependent(ana, "Clara Souza");
    ContractModel second =
        saveContract(
            secondLink,
            ContractStatus.SIGNED,
            nextMonth,
            nextMonth.plusMonths(6),
            clara,
            DayOfWeek.MONDAY);

    assertThat(termService.activateDue(nextMonth, 1)).isEqualTo(1);
    assertThat(statusOf(first.getToken())).isEqualTo(ContractStatus.ACTIVE);
    assertThat(statusOf(second.getToken())).isEqualTo(ContractStatus.SIGNED);

    assertThat(termService.activateDue(nextMonth, 1)).isEqualTo(1);
    assertThat(statusOf(second.getToken())).isEqualTo(ContractStatus.ACTIVE);
  }

  private ContractModel saveContract(
      ClientDriverModel owner,
      ContractStatus status,
      LocalDate startsOn,
      LocalDate endsOn,
      DependentModel dependent,
      DayOfWeek weekday) {
    ScheduleSlotModel slot = new ScheduleSlotModel();
    slot.setWeekday(weekday);
    slot.setLeg(RouteLeg.OUTBOUND);
    slot.setShift(OperationShift.MORNING);
    slot.setPickupTime(LocalTime.of(6, 40));
    ScheduleModel schedule = new ScheduleModel();
    schedule.addSlot(slot);

    ContractItemModel item = new ContractItemModel();
    item.setDependentId(dependent.getId());
    item.setSchoolId(school.getId());
    item.setPickupCityId(city.getId());
    item.setSnapshot(
        new ContractItemModel.Snapshot(
            ContractItemModel.Snapshot.CURRENT_VERSION,
            new ContractItemModel.Snapshot.Dependent(dependent.getName(), LocalDate.of(2016, 5, 4)),
            new ContractItemModel.Snapshot.School(school.getName()),
            new ContractItemModel.Snapshot.Pickup(city.getName(), "SP")));
    item.setPickupZipCode("13015904");
    item.setPickupStreet("Rua A");
    item.setPickupNumber("10");
    item.setSchedule(schedule);

    ContractModel contract = new ContractModel();
    contract.setClientDriver(owner);
    contract.setStatus(status);
    contract.setStartsOn(startsOn);
    contract.setEndsOn(endsOn);
    contract.setTotalAmount(new BigDecimal("4200.00"));
    contract.setInstallments(10);
    contract.setDueDay(5);
    contract.addItem(item);
    return contracts.save(contract);
  }

  private void saveMergedUnlinkedPassenger(DriverModel driver, DependentModel dependent) {
    AddressModel address = new AddressModel();
    address.setCity(city);
    address.setZipCode("13015904");
    address.setStreet("Rua A");
    address.setNumber("10");
    address.setNeighborhood("Centro");
    address = addresses.save(address);

    ScheduleSlotModel slot = new ScheduleSlotModel();
    slot.setWeekday(DayOfWeek.MONDAY);
    slot.setLeg(RouteLeg.OUTBOUND);
    slot.setShift(OperationShift.MORNING);
    slot.setPickupTime(LocalTime.of(6, 40));
    ScheduleModel schedule = new ScheduleModel();
    schedule.addSlot(slot);

    UnlinkedPassengerModel passenger = new UnlinkedPassengerModel();
    passenger.setDriver(driver);
    passenger.setName(dependent.getName());
    passenger.setSchool(school);
    passenger.setAddress(address);
    passenger.setSchoolShift(SchoolShift.MORNING);
    passenger.setSchedule(schedule);
    passenger.setDependentId(dependent.getId());
    unlinkedPassengers.save(passenger);
  }

  private ContractStatus statusOf(String token) {
    return ContractStatus.valueOf(
        jdbc.queryForObject("select status from contract where token = ?", String.class, token));
  }

  private RelationshipStatus linkStatusOf(Long linkId) {
    return RelationshipStatus.valueOf(
        jdbc.queryForObject("select status from client_driver where id = ?", String.class, linkId));
  }

  private DependentModel createDependent(ClientModel client, String name) {
    DependentModel dependent = new DependentModel();
    dependent.setClientId(client.getId());
    dependent.setName(name);
    return dependents.save(dependent);
  }

  private ClientDriverModel createLink(
      ClientModel client, DriverModel driver, RelationshipStatus status) {
    ClientDriverModel model = new ClientDriverModel();
    model.setClient(client);
    model.setDriver(driver);
    model.setOrigin(LinkOrigin.CLIENT_SEARCH);
    model.setStatus(status);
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
}
