package br.com.vanep.contract.repository;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.enums.LinkOrigin;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contract.dto.ContractDependentNameDTO;
import br.com.vanep.contract.enums.ContractMeGroup;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.enums.SignatureStatus;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.model.TermsSnapshotFixtures;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractdocument.service.SignatureDeadlinePolicy;
import br.com.vanep.contracttemplate.model.ContractTemplateModel;
import br.com.vanep.contracttemplate.repository.ContractTemplateRepository;
import br.com.vanep.contracttemplate.service.PublishedContractTemplates;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.schedule.dto.ScheduleSlotRequestDTO;
import br.com.vanep.schedule.service.ScheduleService;
import br.com.vanep.shared.SqlStatementCounter;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class ContractMeQueryRepositoryTest {

  private static final Instant T0 = Instant.parse("2030-01-01T10:00:00Z");
  private static final Pageable EVERYTHING = PageRequest.of(0, 500);
  private static final SignatureDeadlinePolicy DEADLINES =
      new SignatureDeadlinePolicy(Duration.ofHours(48));

  @Autowired private ContractMeQueryRepository queries;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate transactions;
  @Autowired private EntityManagerFactory entityManagerFactory;
  @Autowired private ContractRepository contracts;
  @Autowired private ContractItemRepository items;
  @Autowired private DependentRepository dependents;
  @Autowired private ScheduleService schedules;
  @Autowired private ContractDocumentRepository documents;
  @Autowired private ContractTemplateRepository templates;
  @Autowired private ClientDriverRepository links;
  @Autowired private ClientRepository clients;
  @Autowired private DriverRepository drivers;
  @Autowired private UserRepository users;

  private ContractTemplateModel template;
  private ClientModel maria;
  private DriverModel carlos;
  private final Map<String, ClientDriverModel> linksByPair = new HashMap<>();
  private int sequence;

  @BeforeEach
  void setUp() {
    linksByPair.clear();
    template = templates.save(PublishedContractTemplates.contractV1());
    maria = createClient("Maria Souza");
    carlos = createDriver("Carlos Lima");
  }

  @Test
  void aClientSeesOnlyTheContractsOfItsOwnLinks() {
    ContractModel mine = saveContract(link(maria, carlos), ContractStatus.ACTIVE);
    saveContract(link(createClient("Ana Costa"), carlos), ContractStatus.ACTIVE);
    saveContract(
        link(createClient("Bruno Dias"), createDriver("Pedro Alves")), ContractStatus.ACTIVE);

    Page<ContractModel> found = findPage(asClient(maria), ContractMeGroup.ACTIVE, null);

    assertThat(idsOf(found)).containsExactly(mine.getId());
    assertThat(found.getTotalElements()).isEqualTo(1);
  }

  @Test
  void aDriverSeesOnlyTheContractsOfItsOwnLinks() {
    ContractModel withMaria = saveContract(link(maria, carlos), ContractStatus.ACTIVE);
    ContractModel withAna =
        saveContract(link(createClient("Ana Costa"), carlos), ContractStatus.ACTIVE);
    saveContract(link(maria, createDriver("Pedro Alves")), ContractStatus.ACTIVE);

    Page<ContractModel> found = findPage(asDriver(carlos), ContractMeGroup.ACTIVE, null);

    assertThat(idsOf(found)).containsExactlyInAnyOrder(withMaria.getId(), withAna.getId());
  }

  @Test
  void eachGroupHoldsOnlyItsStatusesAndNeverTheSupersededOrRemovedContracts() {
    ContractModel pending = saveContract(link(maria, carlos), ContractStatus.AWAITING_SIGNATURES);
    ContractModel signed = saveContract(link(maria, carlos), ContractStatus.SIGNED);
    ContractModel suspended = saveContract(link(maria, carlos), ContractStatus.SUSPENDED);
    ContractModel ended = saveContract(link(maria, carlos), ContractStatus.ENDED);
    ContractModel terminated = saveContract(link(maria, carlos), ContractStatus.TERMINATED);
    ContractModel cancelled = saveContract(link(maria, carlos), ContractStatus.CANCELLED);
    saveContract(link(maria, carlos), ContractStatus.SUPERSEDED);
    ContractModel removed = saveContract(link(maria, carlos), ContractStatus.CANCELLED);
    contracts.delete(contracts.findByToken(removed.getToken()).orElseThrow());

    assertThat(idsOf(findPage(asClient(maria), ContractMeGroup.PENDING, null)))
        .containsExactly(pending.getId());
    assertThat(idsOf(findPage(asClient(maria), ContractMeGroup.ACTIVE, null)))
        .containsExactlyInAnyOrder(signed.getId(), suspended.getId());
    assertThat(idsOf(findPage(asClient(maria), ContractMeGroup.CLOSED, null)))
        .containsExactlyInAnyOrder(ended.getId(), terminated.getId(), cancelled.getId());
  }

  @Test
  void countsEachStatusOnceExcludingTheSupersededAndRemovedContracts() {
    ClientModel stranger = createClient("Ana Costa");
    saveContract(link(maria, carlos), ContractStatus.AWAITING_SIGNATURES);
    saveContract(link(maria, carlos), ContractStatus.ACTIVE);
    saveContract(link(maria, carlos), ContractStatus.CANCELLED);
    saveContract(link(maria, carlos), ContractStatus.CANCELLED);
    saveContract(link(maria, carlos), ContractStatus.SUPERSEDED);
    ContractModel removed = saveContract(link(maria, carlos), ContractStatus.ENDED);
    contracts.delete(contracts.findByToken(removed.getToken()).orElseThrow());
    saveContract(link(stranger, carlos), ContractStatus.ACTIVE);

    Map<ContractStatus, Long> counts = countByStatus(asClient(maria));

    assertThat(counts)
        .containsOnly(
            Map.entry(ContractStatus.AWAITING_SIGNATURES, 1L),
            Map.entry(ContractStatus.ACTIVE, 1L),
            Map.entry(ContractStatus.CANCELLED, 2L));
    assertThat(countByStatus(asDriver(carlos)))
        .containsEntry(ContractStatus.ACTIVE, 2L)
        .doesNotContainKey(ContractStatus.SUPERSEDED);
  }

  @Test
  void countsEveryGroupInASingleStatement() {
    saveContract(link(maria, carlos), ContractStatus.AWAITING_SIGNATURES);
    saveContract(link(maria, carlos), ContractStatus.ACTIVE);
    saveContract(link(maria, carlos), ContractStatus.CANCELLED);
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);

    long statements = counter.countStatements(() -> countByStatus(asClient(maria)));

    assertThat(statements).isEqualTo(1);
  }

  @Test
  void theCountsMatchTheTotalOfEachListedGroup() {
    saveContract(link(maria, carlos), ContractStatus.AWAITING_SIGNATURES);
    saveContract(link(maria, carlos), ContractStatus.AWAITING_SIGNATURES);
    saveContract(link(maria, carlos), ContractStatus.SIGNED);
    saveContract(link(maria, carlos), ContractStatus.ENDED);
    saveContract(link(maria, carlos), ContractStatus.SUPERSEDED);
    Map<ContractStatus, Long> counts = countByStatus(asClient(maria));

    for (ContractMeGroup group : ContractMeGroup.values()) {
      long counted =
          counts.entrySet().stream()
              .filter(entry -> group.contains(entry.getKey()))
              .mapToLong(Map.Entry::getValue)
              .sum();

      assertThat(findPage(asClient(maria), group, null).getTotalElements())
          .as("group %s", group)
          .isEqualTo(counted);
    }
  }

  @Test
  void textMatchesTheClientOrTheDriverNameIgnoringCaseAndAccents() {
    ClientModel joao = createClient("João Pedro");
    DriverModel jose = createDriver("José Conceição");
    ContractModel byClient = saveContract(link(joao, carlos), ContractStatus.ACTIVE);
    ContractModel byDriver = saveContract(link(maria, jose), ContractStatus.ACTIVE);
    saveContract(link(maria, carlos), ContractStatus.ACTIVE);
    ClientModel both = createClient("Joana Souza");
    DriverModel driver = createDriver("Pedro Alves");

    saveContract(link(both, driver), ContractStatus.ACTIVE);

    assertThat(idsOf(findPage(asDriver(carlos), ContractMeGroup.ACTIVE, "JOAO")))
        .containsExactly(byClient.getId());
    assertThat(idsOf(findPage(asClient(maria), ContractMeGroup.ACTIVE, "conceicao")))
        .containsExactly(byDriver.getId());
    assertThat(findPage(asDriver(carlos), ContractMeGroup.ACTIVE, "joão").getTotalElements())
        .isEqualTo(1);
  }

  @Test
  void textMatchesTheDriverDisplayNameAndStillTheLegalName() {
    DriverModel driver = createDriver("José Conceição");
    driver.setDisplayName("Trans Vans São João");
    drivers.save(driver);
    ContractModel contract = saveContract(link(maria, driver), ContractStatus.ACTIVE);
    saveContract(link(maria, carlos), ContractStatus.ACTIVE);

    assertThat(idsOf(findPage(asClient(maria), ContractMeGroup.ACTIVE, "trans vans sao")))
        .containsExactly(contract.getId());
    assertThat(idsOf(findPage(asClient(maria), ContractMeGroup.ACTIVE, "conceicao")))
        .containsExactly(contract.getId());
  }

  @Test
  void theClientsActiveContractsAreOrderedByTheDriverDisplayName() {
    DriverModel first = createDriver("Zeca Souza");
    first.setDisplayName("Alfa Vans");
    drivers.save(first);
    DriverModel last = createDriver("Ana Souza");
    last.setDisplayName("Zeta Vans");
    drivers.save(last);
    ContractModel shownLast = saveContract(link(maria, last), ContractStatus.ACTIVE);
    ContractModel shownFirst = saveContract(link(maria, first), ContractStatus.ACTIVE);

    assertThat(idsOf(findPage(asClient(maria), ContractMeGroup.ACTIVE, null)))
        .containsExactly(shownFirst.getId(), shownLast.getId());
  }

  @Test
  void textStaysInsideTheCallersOwnContractsAndTreatsLikeWildcardsLiterally() {
    ContractModel literal =
        saveContract(link(createClient("100% Fiel"), carlos), ContractStatus.ACTIVE);
    saveContract(link(createClient("Ana Costa"), carlos), ContractStatus.ENDED);
    saveContract(link(createClient("100% Fiel"), createDriver("Outro")), ContractStatus.ACTIVE);

    assertThat(idsOf(findPage(asDriver(carlos), ContractMeGroup.ACTIVE, "%")))
        .containsExactly(literal.getId());
    assertThat(findPage(asDriver(carlos), ContractMeGroup.ACTIVE, "_")).isEmpty();
    assertThat(idsOf(findPage(asDriver(carlos), ContractMeGroup.ACTIVE, "   ")))
        .containsExactly(literal.getId());
  }

  @Test
  void textMatchesTheNameOfAStudentIgnoringCaseAndAccents() {
    ContractModel withInes = saveContractOf(link(maria, carlos), "Inês Prado");
    saveContractOf(link(createClient("Ana Costa"), carlos), "Lucas Costa");

    assertThat(idsOf(findPage(asDriver(carlos), ContractMeGroup.ACTIVE, "INES")))
        .containsExactly(withInes.getId());
    assertThat(idsOf(findPage(asClient(maria), ContractMeGroup.ACTIVE, "inês p")))
        .containsExactly(withInes.getId());
    assertThat(findPage(asDriver(carlos), ContractMeGroup.CLOSED, "ines")).isEmpty();
  }

  @Test
  void aContractWithTwoMatchingStudentsAppearsAndCountsOnce() {
    ContractModel first = saveContractOf(link(maria, carlos), "Inês Prado", "Davi Prado");
    ContractModel second = saveContractOf(link(maria, carlos), "Bia Prado", "Caio Prado");

    Page<ContractModel> firstPage =
        transactions.execute(
            status ->
                queries.findPage(
                    new ContractMeFilter(asDriver(carlos), ContractMeGroup.ACTIVE, "prado"),
                    PageRequest.of(0, 1)));

    assertThat(firstPage.getContent()).hasSize(1);
    assertThat(firstPage.getTotalElements()).isEqualTo(2);
    assertThat(idsOf(findPage(asDriver(carlos), ContractMeGroup.ACTIVE, "prado")))
        .containsExactlyInAnyOrder(first.getId(), second.getId());
  }

  @Test
  void aStudentOfSomeoneElsesContractIsNotFound() {
    ClientModel ana = createClient("Ana Costa");
    saveContractOf(link(ana, carlos), "Inês Costa");

    assertThat(findPage(asClient(maria), ContractMeGroup.ACTIVE, "ines")).isEmpty();
    assertThat(findPage(asDriver(createDriver("Pedro")), ContractMeGroup.ACTIVE, "ines")).isEmpty();
  }

  @Test
  void theCallersTurnComesFirstThenTheClosestDeadlineInThePendingGroup() {
    ContractModel notSent = savePending(document -> {});
    ContractModel laterClientTurn =
        savePending(document -> document.setSignatureSentAt(T0.plus(Duration.ofHours(2))));
    ContractModel earlierClientTurn = savePending(document -> document.setSignatureSentAt(T0));
    ContractModel driverTurn =
        savePending(
            document -> {
              document.setSignatureSentAt(T0.minus(Duration.ofHours(30)));
              document.setSignatureClientSignedAt(T0.minus(Duration.ofHours(1)));
            });
    ContractModel withoutDocument =
        saveContract(link(maria, carlos), ContractStatus.AWAITING_SIGNATURES);

    assertThat(idsOf(findPage(asClient(maria), ContractMeGroup.PENDING, null)))
        .containsExactly(
            earlierClientTurn.getId(),
            laterClientTurn.getId(),
            driverTurn.getId(),
            withoutDocument.getId(),
            notSent.getId());
    assertThat(idsOf(findPage(asDriver(carlos), ContractMeGroup.PENDING, null)))
        .containsExactly(
            driverTurn.getId(),
            earlierClientTurn.getId(),
            laterClientTurn.getId(),
            withoutDocument.getId(),
            notSent.getId());
  }

  @Test
  void theDriversTurnComesFirstInThePendingGroupOfTheDriver() {
    ContractModel clientTurn =
        savePendingOf(
            createClient("Ana Costa"),
            document -> document.setSignatureSentAt(T0.minusSeconds(60)));
    ContractModel laterDriverTurn =
        savePendingOf(
            createClient("Bruno Dias"),
            document -> {
              document.setSignatureSentAt(T0);
              document.setSignatureClientSignedAt(T0.plusSeconds(600));
            });
    ContractModel earlierDriverTurn =
        savePendingOf(
            createClient("Carla Dias"),
            document -> {
              document.setSignatureSentAt(T0);
              document.setSignatureClientSignedAt(T0.plusSeconds(60));
            });
    ContractModel finishing =
        savePendingOf(
            createClient("Davi Dias"),
            document -> {
              document.setSignatureSentAt(T0);
              document.setSignatureClientSignedAt(T0.plusSeconds(10));
              document.setSignatureDriverSignedAt(T0.plusSeconds(20));
            });

    assertThat(idsOf(findPage(asDriver(carlos), ContractMeGroup.PENDING, null)))
        .containsExactly(
            earlierDriverTurn.getId(),
            laterDriverTurn.getId(),
            clientTurn.getId(),
            finishing.getId());
  }

  @Test
  void thePendingOrderFollowsTheSignatureStatusAndDeadlineOfEveryReachableState() {
    List<ContractModel> everyState = seedEveryPendingState();

    for (boolean clientCalls : List.of(true, false)) {
      List<Long> expected = expectedPendingOrder(everyState, clientCalls);

      List<Long> found =
          idsOf(
              clientCalls
                  ? findPage(asClient(maria), ContractMeGroup.PENDING, null)
                  : findPage(asDriver(carlos), ContractMeGroup.PENDING, null));

      assertThat(found)
          .as("caller is the %s", clientCalls ? "client" : "driver")
          .isEqualTo(expected);
    }
  }

  @Test
  void theActiveGroupIsOrderedByTheOtherPartyNameWithoutAccentsOrCase() {
    ContractModel zelia = saveContract(link(createClient("Zélia"), carlos), ContractStatus.ACTIVE);
    ContractModel agata = saveContract(link(createClient("Ágata"), carlos), ContractStatus.SIGNED);
    ContractModel bruno =
        saveContract(link(createClient("bruno"), carlos), ContractStatus.SUSPENDED);

    assertThat(idsOf(findPage(asDriver(carlos), ContractMeGroup.ACTIVE, null)))
        .containsExactly(agata.getId(), bruno.getId(), zelia.getId());
  }

  @Test
  void theActiveGroupOfAClientIsOrderedByTheDriverName() {
    ContractModel zeca = saveContract(link(maria, createDriver("Zeca")), ContractStatus.ACTIVE);
    ContractModel abel = saveContract(link(maria, createDriver("Ábel")), ContractStatus.SIGNED);

    assertThat(idsOf(findPage(asClient(maria), ContractMeGroup.ACTIVE, null)))
        .containsExactly(abel.getId(), zeca.getId());
  }

  @Test
  void theActiveGroupBreaksNameTiesByTheLatestStartThenByTheLatestId() {
    ClientModel twin = createClient("Ana Costa");
    ContractModel earlyStart =
        saveContract(link(twin, carlos), ContractStatus.SIGNED, LocalDate.of(2030, 3, 1));
    ContractModel lateStart =
        saveContract(link(twin, carlos), ContractStatus.SUSPENDED, LocalDate.of(2030, 9, 1));
    ContractModel sameStartFirst =
        saveContract(link(twin, carlos), ContractStatus.SIGNED, LocalDate.of(2030, 6, 1));
    ContractModel sameStartSecond =
        saveContract(link(twin, carlos), ContractStatus.SIGNED, LocalDate.of(2030, 6, 1));

    assertThat(idsOf(findPage(asDriver(carlos), ContractMeGroup.ACTIVE, null)))
        .containsExactly(
            lateStart.getId(), sameStartSecond.getId(), sameStartFirst.getId(), earlyStart.getId());
  }

  @Test
  void theClosedGroupIsOrderedByTheLatestActivityOfTheContractOrItsDocument() {
    ContractModel oldest = saveContract(link(maria, carlos), ContractStatus.ENDED);
    setContractUpdatedAt(oldest, T0);
    ContractModel cancelledOnTheDocument =
        saveContract(link(maria, carlos), ContractStatus.CANCELLED);
    setContractUpdatedAt(cancelledOnTheDocument, T0.minusSeconds(500));
    saveDocument(cancelledOnTheDocument, ContractDocumentStatus.READY, document -> {});
    setDocumentUpdatedAt(cancelledOnTheDocument, T0.plusSeconds(900));
    ContractModel tieFirst = saveContract(link(maria, carlos), ContractStatus.TERMINATED);
    setContractUpdatedAt(tieFirst, T0.plusSeconds(400));
    ContractModel tieSecond = saveContract(link(maria, carlos), ContractStatus.ENDED);
    setContractUpdatedAt(tieSecond, T0.plusSeconds(400));

    assertThat(idsOf(findPage(asClient(maria), ContractMeGroup.CLOSED, null)))
        .containsExactly(
            cancelledOnTheDocument.getId(), tieSecond.getId(), tieFirst.getId(), oldest.getId());
  }

  @Test
  void aSortInTheRequestNeverChangesTheOrderOfTheGroup() {
    ContractModel zelia = saveContract(link(createClient("Zélia"), carlos), ContractStatus.ACTIVE);
    ContractModel agata = saveContract(link(createClient("Ágata"), carlos), ContractStatus.SIGNED);
    Pageable sorted = PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "startsOn", "bogus"));

    Page<ContractModel> found =
        transactions.execute(
            status ->
                queries.findPage(
                    new ContractMeFilter(asDriver(carlos), ContractMeGroup.ACTIVE, null), sorted));

    assertThat(idsOf(found)).containsExactly(agata.getId(), zelia.getId());
  }

  @Test
  void totalElementsIsExactWhateverThePageSize() {
    for (int index = 0; index < 5; index++) {
      saveContract(link(maria, carlos), ContractStatus.CANCELLED);
    }
    saveContract(link(maria, carlos), ContractStatus.ACTIVE);
    ContractMeFilter filter = new ContractMeFilter(asClient(maria), ContractMeGroup.CLOSED, null);

    Page<ContractModel> firstPage =
        transactions.execute(s -> queries.findPage(filter, PageRequest.of(0, 2)));
    Page<ContractModel> lastPage =
        transactions.execute(s -> queries.findPage(filter, PageRequest.of(2, 2)));
    Page<ContractModel> beyond =
        transactions.execute(s -> queries.findPage(filter, PageRequest.of(7, 2)));

    assertThat(firstPage.getContent()).hasSize(2);
    assertThat(firstPage.getTotalElements()).isEqualTo(5);
    assertThat(lastPage.getContent()).hasSize(1);
    assertThat(lastPage.getTotalElements()).isEqualTo(5);
    assertThat(beyond.getContent()).isEmpty();
    assertThat(beyond.getTotalElements()).isEqualTo(5);
  }

  @Test
  void loadsThePageWithItsLinkAndBothPartiesInTheSameStatementsWhateverTheNumberOfRows() {
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    saveContract(link(maria, createDriver("Motorista 0")), ContractStatus.ACTIVE);
    long withOne = counter.countStatements(() -> readOnly(() -> touchPage(1)));

    for (int index = 1; index <= 3; index++) {
      saveContract(link(maria, createDriver("Motorista " + index)), ContractStatus.ACTIVE);
    }
    long withFour = counter.countStatements(() -> readOnly(() -> touchPage(4)));

    assertThat(withOne).isEqualTo(2);
    assertThat(withFour).isEqualTo(withOne);
  }

  @Test
  void readsTheDependentNamesOfManyContractsInOneStatementWithoutLoadingTheirSchedules() {
    List<Long> contractIds = new ArrayList<>();
    for (int index = 0; index < 4; index++) {
      contractIds.add(saveContractWithItems(index, "Lucas " + index, "Bia " + index).getId());
    }
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);

    List<List<ContractDependentNameDTO>> read = new ArrayList<>();
    long statements =
        counter.countStatements(
            () -> readOnly(() -> read.add(items.findDependentNamesByContractIdIn(contractIds))));

    assertThat(statements).isEqualTo(1);
    assertThat(read.getFirst())
        .extracting(ContractDependentNameDTO::name)
        .containsExactly(
            "Lucas 0", "Bia 0", "Lucas 1", "Bia 1", "Lucas 2", "Bia 2", "Lucas 3", "Bia 3");
    assertThat(read.getFirst().getFirst().contractId()).isEqualTo(contractIds.getFirst());
  }

  @Test
  void aRemovedItemIsNotListed() {
    ContractModel contract = saveContractWithItems(0, "Lucas", "Bia");
    transactions.executeWithoutResult(
        status -> items.delete(items.findByContractIdIn(List.of(contract.getId())).getLast()));

    assertThat(items.findDependentNamesByContractIdIn(List.of(contract.getId())))
        .extracting(ContractDependentNameDTO::name)
        .containsExactly("Lucas");
  }

  private void touchPage(int expectedRows) {
    Page<ContractModel> page =
        queries.findPage(
            new ContractMeFilter(asClient(maria), ContractMeGroup.ACTIVE, "motorista"),
            PageRequest.of(0, expectedRows));
    assertThat(page.getContent()).hasSize(expectedRows);
    page.getContent()
        .forEach(
            contract -> {
              contract.getClientDriver().getClient().getUser().getName();
              contract.getClientDriver().getDriver().getUser().getName();
            });
  }

  private List<Long> expectedPendingOrder(List<ContractModel> everyState, boolean clientCalls) {
    return transactions.execute(
        status -> {
          Map<Long, ContractDocumentModel> documentsByContract = new HashMap<>();
          documents
              .findAll()
              .forEach(document -> documentsByContract.put(document.getContractId(), document));
          return everyState.stream()
              .sorted(
                  Comparator.<ContractModel, Integer>comparing(
                          contract ->
                              isCallersTurn(documentsByContract.get(contract.getId()), clientCalls)
                                  ? 0
                                  : 1)
                      .thenComparing(
                          contract -> deadlineOf(documentsByContract.get(contract.getId())),
                          Comparator.nullsLast(Comparator.naturalOrder()))
                      .thenComparing(ContractModel::getId, Comparator.reverseOrder()))
              .map(ContractModel::getId)
              .toList();
        });
  }

  private static boolean isCallersTurn(
      @Nullable ContractDocumentModel document, boolean clientCalls) {
    if (document == null) {
      return false;
    }
    SignatureStatus status =
        SignatureStatus.deriveFrom(document, ContractStatus.AWAITING_SIGNATURES);
    return status
        == (clientCalls ? SignatureStatus.AWAITING_CLIENT : SignatureStatus.AWAITING_DRIVER);
  }

  private static @Nullable Instant deadlineOf(@Nullable ContractDocumentModel document) {
    if (document == null) {
      return null;
    }
    return DEADLINES.findTurnDeadline(
        document, SignatureStatus.deriveFrom(document, ContractStatus.AWAITING_SIGNATURES));
  }

  // Each state gets its own moments, with a few repeated on purpose to exercise the id tie-break.
  private List<ContractModel> seedEveryPendingState() {
    List<ContractModel> seeded = new ArrayList<>();
    transactions.executeWithoutResult(
        status -> {
          ClientDriverModel link = link(maria, carlos);
          seeded.add(saveContract(link, ContractStatus.AWAITING_SIGNATURES));
          for (ContractDocumentStatus documentStatus : ContractDocumentStatus.values()) {
            for (int signals = 0; signals < 16; signals++) {
              int signalBits = signals;
              int moment = sequence++ % 5;
              seeded.add(
                  saveContractWithDocument(
                      link, documentStatus, document -> markSignals(document, signalBits, moment)));
            }
          }
        });
    return seeded;
  }

  private static void markSignals(ContractDocumentModel document, int signals, int moment) {
    Instant base = T0.plus(Duration.ofMinutes(moment * 7L));
    if ((signals & 1) != 0) {
      document.setSignatureSentAt(base);
    }
    if ((signals & 2) != 0) {
      document.setSignatureSendFailedAt(base);
    }
    if ((signals & 4) != 0) {
      document.setSignatureClientSignedAt(base.plus(Duration.ofHours(1)));
    }
    if ((signals & 8) != 0) {
      document.setSignatureDriverSignedAt(base.plus(Duration.ofHours(2)));
    }
  }

  private ContractModel saveContractOf(ClientDriverModel link, String... studentNames) {
    return transactions.execute(
        status -> {
          ContractModel contract = saveContract(link, ContractStatus.ACTIVE);
          for (String studentName : studentNames) {
            ContractItemModel item = itemOf(studentName);
            item.setDependentId(createDependent(link.getClient(), studentName).getId());
            contract.addItem(item);
          }
          return contracts.save(contract);
        });
  }

  private DependentModel createDependent(ClientModel client, String name) {
    DependentModel dependent = new DependentModel();
    dependent.setClientId(client.getId());
    dependent.setName(name);
    return dependents.save(dependent);
  }

  private ContractModel saveContractWithItems(int index, String... dependentNames) {
    return transactions.execute(
        status -> {
          ContractModel contract = new ContractModel();
          contract.setClientDriver(link(createClient("Cliente " + index), carlos));
          contract.setStatus(ContractStatus.AWAITING_SIGNATURES);
          contract.setStartsOn(LocalDate.of(2030, 2, 1));
          contract.setEndsOn(LocalDate.of(2030, 12, 1));
          contract.setTotalAmount(new BigDecimal("4200.00"));
          contract.setInstallments(12);
          contract.setDueDay(5);
          for (String dependentName : dependentNames) {
            contract.addItem(itemOf(dependentName));
          }
          return contracts.save(contract);
        });
  }

  private ContractItemModel itemOf(String dependentName) {
    ContractItemModel item = new ContractItemModel();
    item.setDependentId(1L);
    item.setSchoolId(1L);
    item.setPickupCityId(1L);
    item.setPickupStreet("Rua das Flores");
    item.setSnapshot(
        new ContractItemModel.Snapshot(
            ContractItemModel.Snapshot.CURRENT_VERSION,
            new ContractItemModel.Snapshot.Dependent(dependentName, LocalDate.of(2018, 3, 4)),
            new ContractItemModel.Snapshot.School("Escola"),
            new ContractItemModel.Snapshot.Pickup("Campinas", "SP")));
    item.setSchedule(
        schedules.create(
            List.of(
                new ScheduleSlotRequestDTO(
                    DayOfWeek.MONDAY,
                    RouteLeg.OUTBOUND,
                    OperationShift.MORNING,
                    LocalTime.of(6, 40)))));
    return item;
  }

  private void readOnly(Runnable action) {
    TransactionTemplate readOnly = new TransactionTemplate(transactions.getTransactionManager());
    readOnly.setReadOnly(true);
    readOnly.executeWithoutResult(status -> action.run());
  }

  private Page<ContractModel> findPage(
      ContractMeParty party, ContractMeGroup group, @Nullable String text) {
    return transactions.execute(
        status -> queries.findPage(new ContractMeFilter(party, group, text), EVERYTHING));
  }

  private Map<ContractStatus, Long> countByStatus(ContractMeParty party) {
    return transactions.execute(status -> queries.countByStatus(party));
  }

  private static List<Long> idsOf(Page<ContractModel> page) {
    return page.getContent().stream().map(ContractModel::getId).toList();
  }

  private static ContractMeParty asClient(ClientModel client) {
    return new ContractMeParty(UserType.CLIENT, client.getUser().getId());
  }

  private static ContractMeParty asDriver(DriverModel driver) {
    return new ContractMeParty(UserType.DRIVER, driver.getUser().getId());
  }

  private ContractModel savePending(Consumer<ContractDocumentModel> customizer) {
    return savePendingOf(maria, customizer);
  }

  private ContractModel savePendingOf(
      ClientModel client, Consumer<ContractDocumentModel> customizer) {
    return saveContractWithDocument(link(client, carlos), ContractDocumentStatus.READY, customizer);
  }

  private ContractModel saveContractWithDocument(
      ClientDriverModel link,
      ContractDocumentStatus documentStatus,
      Consumer<ContractDocumentModel> customizer) {
    ContractModel contract = saveContract(link, ContractStatus.AWAITING_SIGNATURES);
    saveDocument(contract, documentStatus, customizer);
    return contract;
  }

  private ContractModel saveContract(ClientDriverModel link, ContractStatus status) {
    return saveContract(link, status, LocalDate.of(2030, 2, 1).plusDays(sequence++));
  }

  private ContractModel saveContract(
      ClientDriverModel link, ContractStatus status, LocalDate startsOn) {
    ContractModel contract = new ContractModel();
    contract.setClientDriver(link);
    contract.setStatus(status);
    contract.setStartsOn(startsOn);
    contract.setEndsOn(startsOn.plusMonths(10));
    contract.setTotalAmount(new BigDecimal("4200.00"));
    contract.setInstallments(12);
    contract.setDueDay(5);
    return contracts.save(contract);
  }

  private ContractDocumentModel saveDocument(
      ContractModel contract,
      ContractDocumentStatus status,
      Consumer<ContractDocumentModel> customizer) {
    ContractDocumentModel document = new ContractDocumentModel();
    document.setContractId(contract.getId());
    document.setTemplate(template);
    document.setTermsSnapshot(TermsSnapshotFixtures.oneDependent());
    document.setStatus(status);
    document.setRenderJobToken("job" + sequence++);
    customizer.accept(document);
    return documents.save(document);
  }

  private void setContractUpdatedAt(ContractModel contract, Instant updatedAt) {
    jdbc.update(
        "update contract set updated_at = ? where id = ?",
        OffsetDateTime.ofInstant(updatedAt, ZoneOffset.UTC),
        contract.getId());
  }

  private void setDocumentUpdatedAt(ContractModel contract, Instant updatedAt) {
    jdbc.update(
        "update contract_document set updated_at = ? where contract_id = ?",
        OffsetDateTime.ofInstant(updatedAt, ZoneOffset.UTC),
        contract.getId());
  }

  private ClientModel createClient(String name) {
    ClientModel client = new ClientModel();
    client.setUser(saveUser(UserType.CLIENT, name));
    return clients.save(client);
  }

  private DriverModel createDriver(String name) {
    DriverModel driver = new DriverModel();
    driver.setUser(saveUser(UserType.DRIVER, name));
    driver.setDisplayName(driver.getUser().getName());
    return drivers.save(driver);
  }

  private ClientDriverModel link(ClientModel client, DriverModel driver) {
    return linksByPair.computeIfAbsent(
        client.getId() + ":" + driver.getId(),
        pair -> {
          ClientDriverModel link = new ClientDriverModel();
          link.setClient(client);
          link.setDriver(driver);
          link.setOrigin(LinkOrigin.CLIENT_SEARCH);
          return links.save(link);
        });
  }

  private UserModel saveUser(UserType type, String name) {
    int number = sequence++;
    UserModel user = new UserModel();
    user.setType(type);
    user.setName(name);
    user.setEmail("user" + number + "@vanep.com");
    user.setDocument(String.format("%011d", 30_000_000_000L + number));
    user.setVerified(true);
    user.setTermsAcceptedAt(Instant.now());
    return users.save(user);
  }
}
