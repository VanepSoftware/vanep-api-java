package br.com.vanep.contractdocument.repository;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.clientdriver.enums.LinkOrigin;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.enums.ContractDocumentFailureCode;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.model.ContractDocumentModel.TermsSnapshot;
import br.com.vanep.contractdocument.model.TermsSnapshotFixtures;
import br.com.vanep.contracttemplate.enums.ContractTemplateStatus;
import br.com.vanep.contracttemplate.enums.ContractTemplateType;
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
import java.util.List;
import java.util.Optional;
import java.util.stream.LongStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class ContractDocumentRepositoryTest {

  private static final Instant RENDERED_AT = Instant.parse("2027-01-10T15:20:05Z");
  private static final Instant FAILED_AT = Instant.parse("2027-01-10T15:21:00Z");

  @Autowired private ContractDocumentRepository documents;
  @Autowired private ContractTemplateRepository templates;
  @Autowired private ContractRepository contracts;
  @Autowired private ClientDriverRepository links;
  @Autowired private ClientRepository clients;
  @Autowired private DriverRepository drivers;
  @Autowired private UserRepository users;
  @Autowired private TransactionTemplate transactions;
  @Autowired private EntityManagerFactory entityManagerFactory;

  private ContractTemplateModel template;

  @BeforeEach
  void setUp() {
    template = templates.save(PublishedContractTemplates.contractV1());
  }

  @Test
  void keepsTheWholeTermsSnapshot() {
    TermsSnapshot snapshot = TermsSnapshotFixtures.twoDependentsWithFee();
    ContractDocumentModel saved = documents.save(newPendingDocument(10L, snapshot, "jobtoken01"));

    ContractDocumentModel found = documents.findById(saved.getId()).orElseThrow();

    assertThat(found.getTermsSnapshot()).isEqualTo(snapshot);
    assertThat(found.getStatus()).isEqualTo(ContractDocumentStatus.PENDING);
    assertThat(found.getRenderJobToken()).isEqualTo("jobtoken01");
    assertThat(found.getPdfMediaId()).isNull();
    assertThat(found.getPdfSha256()).isNull();
    assertThat(found.getRenderedAt()).isNull();
    assertThat(found.getCreatedAt()).isNotNull();
  }

  @Test
  void neverRewritesImmutableProofColumns() {
    ContractTemplateModel otherTemplate = new ContractTemplateModel();
    otherTemplate.setContractType(ContractTemplateType.CONTRACT);
    otherTemplate.setVersion(2);
    otherTemplate.setStatus(ContractTemplateStatus.ARCHIVED);
    otherTemplate.setResourcePath("templates/contract/contract-v1.html");
    otherTemplate.setBodySha256(template.getBodySha256());
    otherTemplate.setPublishedAt(Instant.parse("2027-01-11T00:00:00Z"));
    ContractTemplateModel savedOther = templates.save(otherTemplate);

    ContractDocumentModel saved =
        documents.save(newPendingDocument(10L, TermsSnapshotFixtures.oneDependent(), "jobtoken01"));

    transactions.executeWithoutResult(
        status -> {
          ContractDocumentModel loaded = documents.findById(saved.getId()).orElseThrow();
          loaded.setContractId(99L);
          loaded.setTemplate(savedOther);
          loaded.setTermsSnapshot(TermsSnapshotFixtures.twoDependentsWithFee());
        });

    transactions.executeWithoutResult(
        status -> {
          ContractDocumentModel found = documents.findById(saved.getId()).orElseThrow();
          assertThat(found.getContractId()).isEqualTo(10L);
          assertThat(found.getTemplate().getId()).isEqualTo(template.getId());
          assertThat(found.getTermsSnapshot()).isEqualTo(TermsSnapshotFixtures.oneDependent());
        });
  }

  @Test
  void findsTheDocumentsOfSeveralContractsWithTheirTemplateInOneStatement() {
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    documents.save(newPendingDocument(10L, TermsSnapshotFixtures.oneDependent(), "jobtoken10"));
    long withOne = countDocumentReads(counter, List.of(10L));

    LongStream.rangeClosed(11, 13)
        .forEach(
            id -> {
              ContractTemplateModel distinct = new ContractTemplateModel();
              distinct.setContractType(ContractTemplateType.CONTRACT);
              distinct.setVersion((int) id);
              distinct.setStatus(ContractTemplateStatus.ARCHIVED);
              distinct.setResourcePath("templates/contract/contract-v1.html");
              distinct.setBodySha256(template.getBodySha256());
              distinct.setPublishedAt(Instant.parse("2027-01-11T00:00:00Z"));
              ContractTemplateModel savedTemplate = templates.save(distinct);
              ContractDocumentModel doc =
                  newPendingDocument(id, TermsSnapshotFixtures.oneDependent(), "jobtoken" + id);
              doc.setTemplate(savedTemplate);
              documents.save(doc);
            });
    long withFour = countDocumentReads(counter, List.of(10L, 11L, 12L, 13L));

    assertThat(withOne).isEqualTo(1);
    assertThat(withFour).isEqualTo(1);
  }

  @Test
  void markReadyMovesPendingAndFailedToReadyAndNeverOverwritesReady() {
    ContractDocumentModel pending =
        documents.save(newPendingDocument(10L, TermsSnapshotFixtures.oneDependent(), "jobtoken10"));

    int fromPending =
        transactions.execute(
            status -> documents.markReady(pending.getId(), 1L, "a".repeat(64), RENDERED_AT));
    assertThat(fromPending).isEqualTo(1);

    ContractDocumentModel afterReady = documents.findById(pending.getId()).orElseThrow();
    assertThat(afterReady.getStatus()).isEqualTo(ContractDocumentStatus.READY);
    assertThat(afterReady.getPdfMediaId()).isEqualTo(1L);
    assertThat(afterReady.getPdfSha256()).isEqualTo("a".repeat(64));
    assertThat(afterReady.getRenderedAt()).isEqualTo(RENDERED_AT);
    assertThat(afterReady.getFailureCode()).isNull();
    assertThat(afterReady.getFailedAt()).isNull();

    int secondReady =
        transactions.execute(
            status ->
                documents.markReady(
                    pending.getId(), 2L, "b".repeat(64), RENDERED_AT.plusSeconds(60)));
    assertThat(secondReady).isZero();

    ContractDocumentModel untouched = documents.findById(pending.getId()).orElseThrow();
    assertThat(untouched.getPdfMediaId()).isEqualTo(1L);
    assertThat(untouched.getPdfSha256()).isEqualTo("a".repeat(64));
    assertThat(untouched.getRenderedAt()).isEqualTo(RENDERED_AT);

    ContractDocumentModel failed =
        documents.save(newFailedDocument(11L, ContractDocumentFailureCode.STORAGE_FAILED));

    int fromFailed =
        transactions.execute(
            status -> documents.markReady(failed.getId(), 3L, "c".repeat(64), RENDERED_AT));
    assertThat(fromFailed).isEqualTo(1);

    ContractDocumentModel recovered = documents.findById(failed.getId()).orElseThrow();
    assertThat(recovered.getStatus()).isEqualTo(ContractDocumentStatus.READY);
    assertThat(recovered.getPdfMediaId()).isEqualTo(3L);
    assertThat(recovered.getPdfSha256()).isEqualTo("c".repeat(64));
    assertThat(recovered.getRenderedAt()).isEqualTo(RENDERED_AT);
    assertThat(recovered.getFailureCode()).isNull();
    assertThat(recovered.getFailedAt()).isNull();
  }

  @Test
  void markPendingOnlyChangesFailedDocumentsAndUpdatesJobToken() {
    ContractDocumentModel doc =
        documents.save(newPendingDocument(10L, TermsSnapshotFixtures.oneDependent(), "jobtoken10"));

    int fromPending =
        transactions.execute(status -> documents.markPending(doc.getId(), "newtoken"));
    assertThat(fromPending).isZero();
    assertThat(documents.findById(doc.getId()).orElseThrow().getRenderJobToken())
        .isEqualTo("jobtoken10");

    ContractDocumentModel failed =
        documents.save(newFailedDocument(11L, ContractDocumentFailureCode.STORAGE_FAILED));

    int fromFailed =
        transactions.execute(status -> documents.markPending(failed.getId(), "retrytoken11"));
    assertThat(fromFailed).isEqualTo(1);

    ContractDocumentModel retried = documents.findById(failed.getId()).orElseThrow();
    assertThat(retried.getStatus()).isEqualTo(ContractDocumentStatus.PENDING);
    assertThat(retried.getRenderJobToken()).isEqualTo("retrytoken11");
    assertThat(retried.getFailureCode()).isNull();
    assertThat(retried.getFailedAt()).isNull();

    transactions.executeWithoutResult(
        status -> documents.markReady(failed.getId(), 1L, "a".repeat(64), RENDERED_AT));
    int fromReady = transactions.execute(status -> documents.markPending(failed.getId(), "nope"));
    assertThat(fromReady).isZero();
    ContractDocumentModel stillReady = documents.findById(failed.getId()).orElseThrow();
    assertThat(stillReady.getStatus()).isEqualTo(ContractDocumentStatus.READY);
    assertThat(stillReady.getRenderJobToken()).isEqualTo("retrytoken11");
  }

  @Test
  void lockByContractTokenLocksExistingAndSoftDeletedContracts() {
    ClientDriverModel link = createLink();
    ContractModel activeContract = createContract(link, "activecontracttoken000001");
    ContractDocumentModel activeDoc =
        documents.save(
            newPendingDocument(
                activeContract.getId(), TermsSnapshotFixtures.oneDependent(), "jobtoken20"));

    Optional<ContractDocumentModel> lockedActive =
        transactions.execute(status -> documents.lockByContractToken(activeContract.getToken()));
    assertThat(lockedActive).isPresent();
    assertThat(lockedActive.get().getId()).isEqualTo(activeDoc.getId());

    ContractModel deletedContract = createContract(link, "deletedcontracttoken00001");
    ContractDocumentModel deletedDoc =
        documents.save(
            newPendingDocument(
                deletedContract.getId(), TermsSnapshotFixtures.oneDependent(), "jobtoken21"));
    contracts.delete(deletedContract);

    Optional<ContractDocumentModel> lockedDeleted =
        transactions.execute(status -> documents.lockByContractToken(deletedContract.getToken()));
    assertThat(lockedDeleted).isPresent();
    assertThat(lockedDeleted.get().getId()).isEqualTo(deletedDoc.getId());

    Optional<ContractDocumentModel> missing =
        transactions.execute(status -> documents.lockByContractToken("unknowncontracttoken00001"));
    assertThat(missing).isEmpty();
  }

  private ClientDriverModel createLink() {
    UserModel clientUser = new UserModel();
    clientUser.setType(UserType.CLIENT);
    clientUser.setName("Maria Silva");
    clientUser.setEmail("maria@example.com");
    clientUser.setDocument("11144477735");
    clientUser.setVerified(true);
    clientUser.setTermsAcceptedAt(Instant.now());
    clientUser = users.save(clientUser);

    ClientModel client = new ClientModel();
    client.setUser(clientUser);
    client = clients.save(client);

    UserModel driverUser = new UserModel();
    driverUser.setType(UserType.DRIVER);
    driverUser.setName("Carlos Ribeiro");
    driverUser.setEmail("carlos@example.com");
    driverUser.setDocument("52998224725");
    driverUser.setVerified(true);
    driverUser.setTermsAcceptedAt(Instant.now());
    driverUser = users.save(driverUser);

    DriverModel driver = new DriverModel();
    driver.setUser(driverUser);
    driver = drivers.save(driver);

    ClientDriverModel link = new ClientDriverModel();
    link.setClient(client);
    link.setDriver(driver);
    link.setOrigin(LinkOrigin.CLIENT_SEARCH);
    return links.save(link);
  }

  private ContractModel createContract(ClientDriverModel link, String token) {
    ContractModel contract = new ContractModel();
    contract.setToken(token);
    contract.setClientDriver(link);
    contract.setStatus(ContractStatus.AWAITING_SIGNATURES);
    contract.setStartsOn(LocalDate.of(2027, 2, 1));
    contract.setEndsOn(LocalDate.of(2027, 12, 31));
    contract.setTotalAmount(new BigDecimal("1000.00"));
    contract.setInstallments(10);
    contract.setDueDay(10);
    return contracts.save(contract);
  }

  private long countDocumentReads(SqlStatementCounter counter, List<Long> contractIds) {
    TransactionTemplate readOnly = new TransactionTemplate(transactions.getTransactionManager());
    readOnly.setReadOnly(true);
    return counter.countStatements(
        () ->
            readOnly.executeWithoutResult(
                status ->
                    assertThat(documents.findByContractIdIn(contractIds))
                        .hasSize(contractIds.size())
                        .allSatisfy(
                            document ->
                                assertThat(document.getTemplate().getContractType())
                                    .isEqualTo(ContractTemplateType.CONTRACT))));
  }

  // The FAILED state is written by ContractDocumentFailureListener in production.
  private ContractDocumentModel newFailedDocument(
      Long contractId, ContractDocumentFailureCode failureCode) {
    ContractDocumentModel document =
        newPendingDocument(
            contractId, TermsSnapshotFixtures.oneDependent(), "jobtoken" + contractId);
    document.setStatus(ContractDocumentStatus.FAILED);
    document.setFailureCode(failureCode);
    document.setFailedAt(FAILED_AT);
    return document;
  }

  private ContractDocumentModel newPendingDocument(
      Long contractId, TermsSnapshot snapshot, String jobToken) {
    ContractDocumentModel document = new ContractDocumentModel();
    document.setContractId(contractId);
    document.setTemplate(template);
    document.setTermsSnapshot(snapshot);
    document.setStatus(ContractDocumentStatus.PENDING);
    document.setRenderJobToken(jobToken);
    return document;
  }
}
