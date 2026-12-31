package br.com.vanep.clientlookup.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientdriver.enums.RelationshipStatus;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientlookup.ClientLookupTestSupport;
import br.com.vanep.clientlookup.dto.ClientDetailsDependentDTO;
import br.com.vanep.clientlookup.dto.ClientDetailsResponseDTO;
import br.com.vanep.clientlookup.enums.ClientContractState;
import br.com.vanep.contract.enums.ContractSituation;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractItemRepository;
import br.com.vanep.contractreadiness.enums.ContractReadinessField;
import br.com.vanep.contractreadiness.enums.ContractReadinessSubject;
import br.com.vanep.dependent.dto.DependentSchoolDayResponseDTO;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.model.DependentSchoolDayModel;
import br.com.vanep.dependent.repository.DependentSchoolDayRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.schedule.dto.ScheduleSlotRequestDTO;
import br.com.vanep.schedule.service.ScheduleService;
import br.com.vanep.school.model.SchoolModel;
import br.com.vanep.school.repository.SchoolRepository;
import br.com.vanep.shared.SqlStatementCounter;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.shared.enums.SchoolShift;
import br.com.vanep.shared.error.ApiProblemException;
import jakarta.persistence.EntityManagerFactory;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class ClientDetailsServiceTest extends ClientLookupTestSupport {

  @Autowired private ClientDetailsService service;
  @Autowired private SchoolRepository schools;
  @Autowired private DependentSchoolDayRepository schoolDays;
  @Autowired private ContractItemRepository items;
  @Autowired private ScheduleService schedules;
  @Autowired private EntityManagerFactory entityManagerFactory;
  @Autowired private PlatformTransactionManager transactionManager;

  @Test
  void unknownTokenIsNotFound() {
    assertThatThrownBy(() -> service.findDetails("missing"))
        .isInstanceOf(ApiProblemException.class)
        .hasMessageContaining("client.profile.not_found");
  }

  @Test
  void aNewClientHasEmptySectionsAndTheMissingData() {
    ClientModel diego = saveClient("Diego Ramos");

    ClientDetailsResponseDTO details = service.findDetails(diego.getToken());

    assertThat(details.name()).isEqualTo("Diego Ramos");
    assertThat(details.document()).isEqualTo(diego.getUser().getDocument());
    assertThat(details.emailVerified()).isTrue();
    assertThat(details.address()).isNull();
    assertThat(details.dependents()).isEmpty();
    assertThat(details.contracts()).isEmpty();
    assertThat(details.drivers()).isEmpty();
    assertThat(details.missing())
        .extracting(missing -> missing.subject(), missing -> missing.field())
        .containsExactly(
            tuple(ContractReadinessSubject.CLIENT, ContractReadinessField.PHONE),
            tuple(ContractReadinessSubject.CLIENT, ContractReadinessField.ADDRESS));
  }

  @Test
  void dependentsCarryTheirOwnDataAndContractState() {
    ClientModel helena = saveClient("Helena Costa");
    DependentModel pedro = saveCompleteDependent(helena, "Pedro");
    DependentModel sofia = saveDependent(helena, "Sofia");
    ContractModel contract =
        saveContract(saveLink(helena, saveDriver("Marcos")), ContractStatus.ACTIVE);
    addItem(contract, pedro);

    ClientDetailsResponseDTO details = service.findDetails(helena.getToken());

    ClientDetailsDependentDTO first = details.dependents().getFirst();
    assertThat(first.token()).isEqualTo(pedro.getToken());
    assertThat(first.school().name()).isEqualTo("Escola Pedro");
    assertThat(first.school().address()).isNotNull();
    assertThat(first.address().neighborhood()).isEqualTo("Águas Claras");
    assertThat(first.schoolDays())
        .containsExactly(
            new DependentSchoolDayResponseDTO(DayOfWeek.MONDAY, SchoolShift.MORNING),
            new DependentSchoolDayResponseDTO(DayOfWeek.FRIDAY, SchoolShift.AFTERNOON));
    assertThat(first.contractState()).isEqualTo(ClientContractState.CONTRACTED);
    ClientDetailsDependentDTO second = details.dependents().get(1);
    assertThat(second.token()).isEqualTo(sofia.getToken());
    assertThat(second.school()).isNull();
    assertThat(second.schoolDays()).isEmpty();
    assertThat(second.contractState()).isEqualTo(ClientContractState.NONE);
    assertThat(details.missing())
        .filteredOn(missing -> missing.subject() == ContractReadinessSubject.DEPENDENT)
        .extracting(missing -> missing.dependentToken())
        .containsOnly(sofia.getToken());
  }

  @Test
  void contractsComeLatestStartFirstAndOnlyFromThisClient() {
    ClientModel helena = saveClient("Helena Costa");
    DriverModel marcos = saveDriver("Marcos");
    ClientDriverModel link = saveLink(helena, marcos);
    ContractModel older = saveContract(link, ContractStatus.ENDED);
    ContractModel newer = saveContract(link, ContractStatus.AWAITING_SIGNATURES);
    addItem(newer, saveDependent(helena, "Pedro"));
    addItem(newer, saveDependent(helena, "Sofia"));
    saveContract(saveLink(saveClient("Outra"), marcos), ContractStatus.ACTIVE);

    ClientDetailsResponseDTO details = service.findDetails(helena.getToken());

    assertThat(details.contracts())
        .extracting(
            row -> row.token(),
            row -> row.dependentNames(),
            row -> row.driverToken(),
            row -> row.situation())
        .containsExactly(
            tuple(
                newer.getToken(),
                List.of("Pedro", "Sofia"),
                marcos.getToken(),
                ContractSituation.AWAITING_SIGNATURES),
            tuple(older.getToken(), List.of(), marcos.getToken(), ContractSituation.ENDED));
  }

  @Test
  void driversComeNewestLinkFirst() {
    ClientModel helena = saveClient("Helena Costa");
    saveLink(helena, saveDriver("Primeiro"));
    saveLink(helena, saveDriver("Segundo"));

    ClientDetailsResponseDTO details = service.findDetails(helena.getToken());

    assertThat(details.drivers())
        .extracting(driver -> driver.driverName(), driver -> driver.status())
        .containsExactly(
            tuple("Segundo", RelationshipStatus.PENDING),
            tuple("Primeiro", RelationshipStatus.PENDING));
  }

  @Test
  void statementsDoNotGrowWithDependentsAndContracts() {
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    ClientModel helena = saveClient("Helena Costa");
    addDependentWithContract(helena, "Pedro");
    long one = counter.countStatements(() -> service.findDetails(helena.getToken()));
    addDependentWithContract(helena, "Sofia");
    addDependentWithContract(helena, "Lia");
    addDependentWithContract(helena, "Noah");

    long four =
        counter.countStatements(
            () -> assertThat(service.findDetails(helena.getToken()).contracts()).hasSize(4));

    assertThat(four).isEqualTo(one);
  }

  private void addDependentWithContract(ClientModel client, String name) {
    DependentModel dependent = saveCompleteDependent(client, name);
    addItem(
        saveContract(saveLink(client, saveDriver("Motorista " + name)), ContractStatus.ACTIVE),
        dependent);
  }

  private DependentModel saveCompleteDependent(ClientModel client, String name) {
    SchoolModel school = new SchoolModel();
    school.setName("Escola " + name);
    school.setAddressId(saveAddress("Brasília", "Asa Sul").getId());
    school.setCity(cities.findAll().getLast());
    Long schoolId = schools.save(school).getId();
    DependentModel dependent =
        saveDependent(
            client,
            name,
            model -> {
              model.setBirthDate(LocalDate.of(2017, 5, 10));
              model.setSchoolId(schoolId);
              model.setAddressId(saveAddress("Brasília", "Águas Claras").getId());
            });
    saveSchoolDay(dependent, DayOfWeek.FRIDAY, SchoolShift.AFTERNOON);
    saveSchoolDay(dependent, DayOfWeek.MONDAY, SchoolShift.MORNING);
    return dependent;
  }

  private void saveSchoolDay(DependentModel dependent, DayOfWeek weekday, SchoolShift shift) {
    DependentSchoolDayModel day = new DependentSchoolDayModel();
    day.setDependentId(dependent.getId());
    day.setWeekday(weekday);
    day.setSchoolShift(shift);
    schoolDays.save(day);
  }

  private void addItem(ContractModel contract, DependentModel dependent) {
    new TransactionTemplate(transactionManager)
        .executeWithoutResult(
            status -> {
              ContractItemModel item = new ContractItemModel();
              item.setContract(contract);
              item.setDependentId(dependent.getId());
              item.setSchoolId(1L);
              item.setPickupCityId(1L);
              item.setPickupStreet("Rua das Flores");
              item.setSnapshot(
                  new ContractItemModel.Snapshot(
                      ContractItemModel.Snapshot.CURRENT_VERSION,
                      new ContractItemModel.Snapshot.Dependent(
                          dependent.getName(), LocalDate.of(2018, 3, 4)),
                      new ContractItemModel.Snapshot.School("Escola"),
                      new ContractItemModel.Snapshot.Pickup("Brasília", "DF")));
              item.setSchedule(
                  schedules.create(
                      List.of(
                          new ScheduleSlotRequestDTO(
                              DayOfWeek.MONDAY,
                              RouteLeg.OUTBOUND,
                              OperationShift.MORNING,
                              LocalTime.of(6, 40)))));
              items.save(item);
            });
  }
}
