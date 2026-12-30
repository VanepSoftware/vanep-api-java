package br.com.vanep.contract.repository;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.enums.LinkOrigin;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contract.enums.ContractSituation;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.model.TermsSnapshotFixtures;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contracttemplate.model.ContractTemplateModel;
import br.com.vanep.contracttemplate.repository.ContractTemplateRepository;
import br.com.vanep.contracttemplate.service.PublishedContractTemplates;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.shared.SqlStatementCounter;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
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
class ContractAdminQueryRepositoryTest {

  private static final Instant T0 = Instant.parse("2030-01-01T10:00:00Z");
  private static final Pageable EVERYTHING = PageRequest.of(0, 500);

  @Autowired private ContractAdminQueryRepository queries;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private TransactionTemplate transactions;
  @Autowired private EntityManagerFactory entityManagerFactory;
  @Autowired private ContractRepository contracts;
  @Autowired private ContractDocumentRepository documents;
  @Autowired private ContractTemplateRepository templates;
  @Autowired private ClientDriverRepository links;
  @Autowired private ClientRepository clients;
  @Autowired private DriverRepository drivers;
  @Autowired private UserRepository users;

  private ContractTemplateModel template;
  private ClientDriverModel defaultLink;
  private int sequence;

  @BeforeEach
  void setUp() {
    template = templates.save(PublishedContractTemplates.contractV1());
    defaultLink = createLink("Maria Souza", "Carlos Lima");
  }

  record Seeded(ContractModel contract, @Nullable ContractDocumentModel document) {
    ContractSituation situation() {
      return ContractSituation.deriveFrom(contract.getStatus(), document);
    }

    boolean needsAction() {
      ContractSituation situation = situation();
      boolean deliveryProblem =
          document != null
              && (document.getSignatureDeliveryFailedAt() != null
                  || document.getSignatureDocumentMissingAt() != null);
      return situation == ContractSituation.DOCUMENT_FAILED
          || situation == ContractSituation.SEND_FAILED
          || ((situation == ContractSituation.AWAITING_CLIENT
                  || situation == ContractSituation.AWAITING_DRIVER)
              && deliveryProblem);
    }
  }

  @Test
  void eachSituationFilterReturnsExactlyTheContractsTheJavaRuleClassifiesWithIt() {
    List<Seeded> everyState = seedEveryReachableState();

    for (ContractSituation situation : ContractSituation.values()) {
      List<Long> expected =
          everyState.stream()
              .filter(seeded -> seeded.situation() == situation)
              .map(seeded -> seeded.contract().getId())
              .toList();

      Page<ContractModel> found = findPage(filter(Set.of(situation), false));

      assertThat(expected).as("a seeded state reaches %s", situation).isNotEmpty();
      assertThat(idsOf(found))
          .as("situation %s", situation)
          .containsExactlyInAnyOrderElementsOf(expected);
      assertThat(found.getTotalElements()).isEqualTo(expected.size());
    }
  }

  @Test
  void everyContractMatchesExactlyOneSituation() {
    List<Seeded> everyState = seedEveryReachableState();
    List<Long> matched = new ArrayList<>();

    for (ContractSituation situation : ContractSituation.values()) {
      matched.addAll(idsOf(findPage(filter(Set.of(situation), false))));
    }

    assertThat(matched)
        .containsExactlyInAnyOrderElementsOf(
            everyState.stream().map(seeded -> seeded.contract().getId()).toList());
  }

  @Test
  void needsActionReturnsFailuresAndDeliveryProblemsOfContractsAwaitingTheSignatures() {
    List<Seeded> everyState = seedEveryReachableState();
    List<Long> expected =
        everyState.stream()
            .filter(Seeded::needsAction)
            .map(seeded -> seeded.contract().getId())
            .toList();

    Page<ContractModel> found = findPage(filter(Set.of(), true));

    assertThat(expected).isNotEmpty();
    assertThat(idsOf(found)).containsExactlyInAnyOrderElementsOf(expected);
    assertThat(found.getTotalElements()).isEqualTo(expected.size());
  }

  @Test
  void needsActionAndSituationAreJoinedWithOr() {
    List<Seeded> everyState = seedEveryReachableState();
    List<Long> expected =
        everyState.stream()
            .filter(
                seeded -> seeded.needsAction() || seeded.situation() == ContractSituation.ACTIVE)
            .map(seeded -> seeded.contract().getId())
            .toList();

    Page<ContractModel> found = findPage(filter(Set.of(ContractSituation.ACTIVE), true));

    assertThat(idsOf(found)).containsExactlyInAnyOrderElementsOf(expected);
  }

  @Test
  void repeatedSituationsAreJoinedWithOr() {
    ContractModel awaitingClient = saveAwaitingClient();
    ContractModel signed = saveContract(defaultLink, ContractStatus.SIGNED);
    saveContract(defaultLink, ContractStatus.ACTIVE);

    Page<ContractModel> found =
        findPage(
            filter(EnumSet.of(ContractSituation.AWAITING_CLIENT, ContractSituation.SIGNED), false));

    assertThat(idsOf(found)).containsExactlyInAnyOrder(awaitingClient.getId(), signed.getId());
  }

  @Test
  void anEmptyFilterReturnsEveryContractIncludingThoseWithoutDocument() {
    ContractModel withoutDocument = saveContract(defaultLink, ContractStatus.AWAITING_SIGNATURES);
    ContractModel withDocument = saveAwaitingClient();

    Page<ContractModel> found = findPage(ContractAdminFilter.none());

    assertThat(idsOf(found))
        .containsExactlyInAnyOrder(withoutDocument.getId(), withDocument.getId());
  }

  @Test
  void textMatchesThePartOfTheClientNameIgnoringCaseAndAccents() {
    ContractModel joao = saveActiveContractOf("João da Silva", "Pedro Alves");
    saveActiveContractOf("Ana Costa", "Pedro Alves");

    assertThat(idsOf(findPage(withText("JOAO")))).containsExactly(joao.getId());
    assertThat(idsOf(findPage(withText("joão")))).containsExactly(joao.getId());
    assertThat(idsOf(findPage(withText("da sil")))).containsExactly(joao.getId());
  }

  @Test
  void textMatchesThePartOfTheDriverNameIgnoringCaseAndAccents() {
    ContractModel conceicao = saveActiveContractOf("Ana Costa", "José Conceição");
    saveActiveContractOf("Ana Costa", "Pedro Alves");

    assertThat(idsOf(findPage(withText("CONCEICAO")))).containsExactly(conceicao.getId());
    assertThat(idsOf(findPage(withText("josé c")))).containsExactly(conceicao.getId());
  }

  @Test
  void textMatchesTheStartOfTheContractTokenButNotItsMiddle() {
    ContractModel first = saveContract(defaultLink, ContractStatus.ACTIVE);
    ContractModel second = saveContract(defaultLink, ContractStatus.ENDED);
    String prefix = first.getToken().substring(0, 12).toUpperCase();
    String middle = second.getToken().substring(4, 16);

    assertThat(idsOf(findPage(withText(prefix)))).containsExactly(first.getId());
    assertThat(idsOf(findPage(withText(middle)))).isEmpty();
  }

  @Test
  void textTreatsPercentAndUnderscoreLiterally() {
    saveActiveContractOf("Ana Costa", "Pedro Alves");
    ContractModel literal = saveActiveContractOf("100% Fiel_Cliente", "Pedro Alves");

    assertThat(idsOf(findPage(withText("%")))).containsExactly(literal.getId());
    assertThat(idsOf(findPage(withText("_")))).containsExactly(literal.getId());
    assertThat(idsOf(findPage(withText("fiel_c")))).containsExactly(literal.getId());
    assertThat(idsOf(findPage(withText("fielXc")))).isEmpty();
  }

  @Test
  void aBlankTextAndABlankDriverDoNotRestrict() {
    ContractModel contract = saveContract(defaultLink, ContractStatus.ACTIVE);

    ContractAdminFilter blank = new ContractAdminFilter(Set.of(), false, "   ", "  ", null, null);

    assertThat(idsOf(findPage(blank))).containsExactly(contract.getId());
  }

  @Test
  void driverReturnsOnlyTheContractsOfThatDriverToken() {
    ContractModel mine = saveContract(defaultLink, ContractStatus.ACTIVE);
    ClientDriverModel otherLink = createLink("Ana Costa", "Pedro Alves");
    saveContract(otherLink, ContractStatus.ACTIVE);

    ContractAdminFilter filter =
        new ContractAdminFilter(
            Set.of(), false, null, defaultLink.getDriver().getToken(), null, null);

    assertThat(idsOf(findPage(filter))).containsExactly(mine.getId());
    assertThat(
            idsOf(findPage(new ContractAdminFilter(Set.of(), false, null, "unknown", null, null))))
        .isEmpty();
  }

  @Test
  void updatedFromComparesTheLastActivityOfTheContractAndOfItsDocument() {
    ContractModel contractOnly = saveContract(defaultLink, ContractStatus.ACTIVE);
    setContractUpdatedAt(contractOnly, T0.plusSeconds(100));
    ContractModel documentLater = saveAwaitingClient();
    setContractUpdatedAt(documentLater, T0);
    setDocumentUpdatedAt(documentLater, T0.plusSeconds(300));
    ContractModel documentEarlier = saveAwaitingClient();
    setContractUpdatedAt(documentEarlier, T0.plusSeconds(50));
    setDocumentUpdatedAt(documentEarlier, T0);

    assertThat(idsOf(findPage(updatedFrom(T0.plusSeconds(100)))))
        .containsExactlyInAnyOrder(contractOnly.getId(), documentLater.getId());
    assertThat(idsOf(findPage(updatedFrom(T0.plusSeconds(301))))).isEmpty();
    assertThat(idsOf(findPage(updatedFrom(T0))))
        .containsExactlyInAnyOrder(
            contractOnly.getId(), documentLater.getId(), documentEarlier.getId());
  }

  @Test
  void documentStatusKeepsOnlyContractsWhoseDocumentHasThatStatus() {
    saveContract(defaultLink, ContractStatus.AWAITING_SIGNATURES);
    saveContractWithDocument(ContractDocumentStatus.PENDING, document -> {});
    ContractModel failed = saveContractWithDocument(ContractDocumentStatus.FAILED, document -> {});
    saveAwaitingClient();

    ContractAdminFilter filter =
        new ContractAdminFilter(Set.of(), false, null, null, null, ContractDocumentStatus.FAILED);

    assertThat(idsOf(findPage(filter))).containsExactly(failed.getId());
    assertThat(findPage(filter).getTotalElements()).isEqualTo(1);
  }

  @Test
  void sortsByTheLastActivityOfTheContractAndItsDocumentWithTheIdAsTieBreaker() {
    ContractModel oldest = saveContract(defaultLink, ContractStatus.ACTIVE);
    setContractUpdatedAt(oldest, T0);
    ContractModel documentMovedIt = saveAwaitingClient();
    setContractUpdatedAt(documentMovedIt, T0.minusSeconds(500));
    setDocumentUpdatedAt(documentMovedIt, T0.plusSeconds(900));
    ContractModel tieFirst = saveContract(defaultLink, ContractStatus.ENDED);
    setContractUpdatedAt(tieFirst, T0.plusSeconds(400));
    ContractModel tieSecond = saveContract(defaultLink, ContractStatus.CANCELLED);
    setContractUpdatedAt(tieSecond, T0.plusSeconds(400));

    assertThat(idsOf(findPage(ContractAdminFilter.none(), Sort.Direction.ASC, EVERYTHING)))
        .containsExactly(
            oldest.getId(), tieSecond.getId(), tieFirst.getId(), documentMovedIt.getId());
    assertThat(idsOf(findPage(ContractAdminFilter.none(), Sort.Direction.DESC, EVERYTHING)))
        .containsExactly(
            documentMovedIt.getId(), tieSecond.getId(), tieFirst.getId(), oldest.getId());
  }

  @Test
  void combinesEveryFilterWithAnd() {
    ContractModel target = saveAwaitingClientOf(defaultLink);
    setContractUpdatedAt(target, T0.plusSeconds(10));
    setDocumentUpdatedAt(target, T0.plusSeconds(10));
    ContractModel tooOld = saveAwaitingClientOf(defaultLink);
    setContractUpdatedAt(tooOld, T0.minusSeconds(10));
    setDocumentUpdatedAt(tooOld, T0.minusSeconds(10));
    ClientDriverModel otherLink = createLink("Maria Souza", "Outro Motorista");
    setContractUpdatedAt(saveAwaitingClientOf(otherLink), T0.plusSeconds(10));
    setContractUpdatedAt(saveContract(defaultLink, ContractStatus.ACTIVE), T0.plusSeconds(10));

    ContractAdminFilter filter =
        new ContractAdminFilter(
            Set.of(ContractSituation.AWAITING_CLIENT),
            false,
            "maria",
            defaultLink.getDriver().getToken(),
            T0,
            ContractDocumentStatus.READY);

    assertThat(idsOf(findPage(filter))).containsExactly(target.getId());
  }

  @Test
  void totalElementsIsExactWhateverThePageSize() {
    for (int index = 0; index < 5; index++) {
      saveContractWithDocument(ContractDocumentStatus.FAILED, document -> {});
    }
    saveContract(defaultLink, ContractStatus.ACTIVE);
    ContractAdminFilter filter = filter(Set.of(), true);

    Page<ContractModel> firstPage = findPage(filter, Sort.Direction.ASC, PageRequest.of(0, 1));
    Page<ContractModel> lastPage = findPage(filter, Sort.Direction.ASC, PageRequest.of(4, 1));
    Page<ContractModel> beyond = findPage(filter, Sort.Direction.ASC, PageRequest.of(7, 1));

    assertThat(firstPage.getContent()).hasSize(1);
    assertThat(firstPage.getTotalElements()).isEqualTo(5);
    assertThat(firstPage.getTotalPages()).isEqualTo(5);
    assertThat(lastPage.getContent()).hasSize(1);
    assertThat(lastPage.getTotalElements()).isEqualTo(5);
    assertThat(beyond.getContent()).isEmpty();
    assertThat(beyond.getTotalElements()).isEqualTo(5);
  }

  @Test
  void aRemovedContractIsNeitherListedNorCounted() {
    ContractModel kept = saveContract(defaultLink, ContractStatus.ACTIVE);
    ContractModel removed = saveContract(defaultLink, ContractStatus.ACTIVE);
    contracts.delete(contracts.findByToken(removed.getToken()).orElseThrow());

    Page<ContractModel> found =
        findPage(ContractAdminFilter.none(), Sort.Direction.DESC, PageRequest.of(0, 1));

    assertThat(idsOf(found)).containsExactly(kept.getId());
    assertThat(found.getTotalElements()).isEqualTo(1);
  }

  @Test
  void loadsThePageWithItsLinkAndBothPartiesInTheSameStatementsWhateverTheNumberOfRows() {
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    saveAwaitingClientOf(createLink("Cliente 0", "Motorista 0"));
    long withOne = counter.countStatements(() -> readOnly(() -> touchPage(1)));

    for (int index = 1; index <= 3; index++) {
      saveAwaitingClientOf(createLink("Cliente " + index, "Motorista " + index));
    }
    long withFour = counter.countStatements(() -> readOnly(() -> touchPage(4)));

    assertThat(withOne).isEqualTo(2);
    assertThat(withFour).isEqualTo(withOne);
  }

  private void touchPage(int expectedRows) {
    Page<ContractModel> page =
        findPage(
            new ContractAdminFilter(Set.of(), false, "cliente", null, null, null),
            Sort.Direction.DESC,
            PageRequest.of(0, expectedRows));
    assertThat(page.getContent()).hasSize(expectedRows);
    page.getContent()
        .forEach(
            contract -> {
              contract.getClientDriver().getClient().getUser().getEmail();
              contract.getClientDriver().getDriver().getUser().getEmail();
            });
  }

  private void readOnly(Runnable action) {
    TransactionTemplate readOnly = new TransactionTemplate(transactions.getTransactionManager());
    readOnly.setReadOnly(true);
    readOnly.executeWithoutResult(status -> action.run());
  }

  private Page<ContractModel> findPage(ContractAdminFilter filter) {
    return findPage(filter, Sort.Direction.DESC, EVERYTHING);
  }

  private Page<ContractModel> findPage(
      ContractAdminFilter filter, Sort.Direction direction, Pageable pageable) {
    return transactions.execute(status -> queries.findPage(filter, direction, pageable));
  }

  private static List<Long> idsOf(Page<ContractModel> page) {
    return page.getContent().stream().map(ContractModel::getId).toList();
  }

  private static ContractAdminFilter filter(
      Set<ContractSituation> situations, boolean needsAction) {
    return new ContractAdminFilter(situations, needsAction, null, null, null, null);
  }

  private static ContractAdminFilter withText(String text) {
    return new ContractAdminFilter(Set.of(), false, text, null, null, null);
  }

  private static ContractAdminFilter updatedFrom(Instant instant) {
    return new ContractAdminFilter(Set.of(), false, null, null, instant, null);
  }

  private List<Seeded> seedEveryReachableState() {
    List<Seeded> seeded = new ArrayList<>();
    transactions.executeWithoutResult(
        status -> {
          for (ContractStatus contractStatus : ContractStatus.values()) {
            if (contractStatus != ContractStatus.AWAITING_SIGNATURES) {
              seeded.add(seed(contractStatus, null, document -> {}));
              seeded.add(
                  seed(
                      contractStatus,
                      ContractDocumentStatus.READY,
                      document -> document.setSignatureSentAt(T0)));
              continue;
            }
            seeded.add(seed(contractStatus, null, document -> {}));
            for (ContractDocumentStatus documentStatus : ContractDocumentStatus.values()) {
              for (int signals = 0; signals < 16; signals++) {
                int diagnostics = documentStatus == ContractDocumentStatus.READY ? 4 : 1;
                for (int diagnostic = 0; diagnostic < diagnostics; diagnostic++) {
                  int signalBits = signals;
                  int diagnosticBits = diagnostic;
                  seeded.add(
                      seed(
                          contractStatus,
                          documentStatus,
                          document -> markSignals(document, signalBits, diagnosticBits)));
                }
              }
            }
          }
        });
    return seeded;
  }

  private static void markSignals(ContractDocumentModel document, int signals, int diagnostics) {
    if ((signals & 1) != 0) {
      document.setSignatureSentAt(T0);
    }
    if ((signals & 2) != 0) {
      document.setSignatureSendFailedAt(T0);
    }
    if ((signals & 4) != 0) {
      document.setSignatureClientSignedAt(T0);
    }
    if ((signals & 8) != 0) {
      document.setSignatureDriverSignedAt(T0);
    }
    if ((diagnostics & 1) != 0) {
      document.setSignatureDeliveryFailedAt(T0);
    }
    if ((diagnostics & 2) != 0) {
      document.setSignatureDocumentMissingAt(T0);
    }
  }

  private Seeded seed(
      ContractStatus status,
      @Nullable ContractDocumentStatus documentStatus,
      Consumer<ContractDocumentModel> customizer) {
    ContractModel contract = saveContract(defaultLink, status);
    if (documentStatus == null) {
      return new Seeded(contract, null);
    }
    return new Seeded(contract, saveDocument(contract, documentStatus, customizer));
  }

  private ContractModel saveAwaitingClient() {
    return saveAwaitingClientOf(defaultLink);
  }

  private ContractModel saveAwaitingClientOf(ClientDriverModel link) {
    ContractModel contract = saveContract(link, ContractStatus.AWAITING_SIGNATURES);
    saveDocument(
        contract, ContractDocumentStatus.READY, document -> document.setSignatureSentAt(T0));
    return contract;
  }

  private ContractModel saveContractWithDocument(
      ContractDocumentStatus status, Consumer<ContractDocumentModel> customizer) {
    ContractModel contract = saveContract(defaultLink, ContractStatus.AWAITING_SIGNATURES);
    saveDocument(contract, status, customizer);
    return contract;
  }

  private ContractModel saveActiveContractOf(String clientName, String driverName) {
    return saveContract(createLink(clientName, driverName), ContractStatus.ACTIVE);
  }

  private ContractModel saveContract(ClientDriverModel link, ContractStatus status) {
    LocalDate startsOn = LocalDate.of(2030, 2, 1).plusDays(sequence++);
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

  private ClientDriverModel createLink(String clientName, String driverName) {
    ClientModel client = new ClientModel();
    client.setUser(saveUser(UserType.CLIENT, clientName));
    client = clients.save(client);
    DriverModel driver = new DriverModel();
    driver.setUser(saveUser(UserType.DRIVER, driverName));
    driver.setDisplayName(driver.getUser().getName());
    driver = drivers.save(driver);

    ClientDriverModel link = new ClientDriverModel();
    link.setClient(client);
    link.setDriver(driver);
    link.setOrigin(LinkOrigin.CLIENT_SEARCH);
    return links.save(link);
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
