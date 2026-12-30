package br.com.vanep.contractdocument.listener;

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
import br.com.vanep.contractdocument.exception.ContractDocumentRenderException;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.model.TermsSnapshotFixtures;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contracttemplate.model.ContractTemplateModel;
import br.com.vanep.contracttemplate.repository.ContractTemplateRepository;
import br.com.vanep.contracttemplate.service.PublishedContractTemplates;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.event.JobEvent;
import br.com.vanep.job.handler.PermanentJobFailureException;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;

// The PENDING -> FAILED transition lives only in the listener (a conditional UPDATE in a
// savepoint); the end-to-end paths through the job queue are in GenerateContractPdfJobHandlerTest.
@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class ContractDocumentFailureListenerTest {

  @Autowired private ContractDocumentFailureListener listener;
  @Autowired private ContractDocumentRepository documents;
  @Autowired private ContractTemplateRepository templates;
  @Autowired private ContractRepository contracts;
  @Autowired private ClientDriverRepository links;
  @Autowired private ClientRepository clients;
  @Autowired private DriverRepository drivers;
  @Autowired private UserRepository users;
  @Autowired private TransactionTemplate transactions;

  private ContractTemplateModel template;
  private ClientDriverModel link;

  @BeforeEach
  void setUp() {
    template = templates.save(PublishedContractTemplates.contractV1());
    link = createLink();
  }

  @Test
  void marksPendingDocumentFailedWithTheCodeFromTheFailure() {
    ContractModel contract = createContract("pendingcontracttoken00001");
    ContractDocumentModel document = documents.save(newPendingDocument(contract));

    gaveUp(contract.getToken(), ContractDocumentFailureCode.STORAGE_FAILED);

    ContractDocumentModel failed = documents.findById(document.getId()).orElseThrow();
    assertThat(failed.getStatus()).isEqualTo(ContractDocumentStatus.FAILED);
    assertThat(failed.getFailureCode()).isEqualTo(ContractDocumentFailureCode.STORAGE_FAILED);
    assertThat(failed.getFailedAt()).isNotNull();
    assertThat(failed.getUpdatedAt()).isEqualTo(failed.getFailedAt());
  }

  @Test
  void failureWithoutRenderCauseIsUnknown() {
    ContractModel contract = createContract("unknowncontracttoken00001");
    ContractDocumentModel document = documents.save(newPendingDocument(contract));

    transactions.executeWithoutResult(
        status ->
            listener.onJobGaveUp(
                event(
                    JobType.GENERATE_CONTRACT_PDF.name(),
                    Map.of("contractToken", contract.getToken()),
                    new IllegalStateException("worker died"))));

    assertThat(documents.findById(document.getId()).orElseThrow().getFailureCode())
        .isEqualTo(ContractDocumentFailureCode.UNKNOWN);
  }

  @Test
  void keepsTheFirstFailureOfAnAlreadyFailedDocument() {
    ContractModel contract = createContract("failedcontracttoken000001");
    ContractDocumentModel document = documents.save(newPendingDocument(contract));
    gaveUp(contract.getToken(), ContractDocumentFailureCode.RENDER_FAILED);
    Instant firstFailedAt = documents.findById(document.getId()).orElseThrow().getFailedAt();

    gaveUp(contract.getToken(), ContractDocumentFailureCode.STORAGE_FAILED);

    ContractDocumentModel stillFailed = documents.findById(document.getId()).orElseThrow();
    assertThat(stillFailed.getStatus()).isEqualTo(ContractDocumentStatus.FAILED);
    assertThat(stillFailed.getFailureCode()).isEqualTo(ContractDocumentFailureCode.RENDER_FAILED);
    assertThat(stillFailed.getFailedAt()).isEqualTo(firstFailedAt);
  }

  @Test
  void neverChangesAReadyDocument() {
    ContractModel contract = createContract("readycontracttoken0000001");
    ContractDocumentModel document = documents.save(newPendingDocument(contract));
    transactions.executeWithoutResult(
        status ->
            documents.markReady(
                document.getId(), 1L, "a".repeat(64), Instant.parse("2027-01-10T15:20:05Z")));

    gaveUp(contract.getToken(), ContractDocumentFailureCode.RENDER_FAILED);

    ContractDocumentModel stillReady = documents.findById(document.getId()).orElseThrow();
    assertThat(stillReady.getStatus()).isEqualTo(ContractDocumentStatus.READY);
    assertThat(stillReady.getFailureCode()).isNull();
    assertThat(stillReady.getFailedAt()).isNull();
  }

  @Test
  void ignoresOtherJobTypesAndPayloadsWithoutContractToken() {
    ContractModel contract = createContract("othercontracttoken0000001");
    ContractDocumentModel document = documents.save(newPendingDocument(contract));

    transactions.executeWithoutResult(
        status -> {
          listener.onJobGaveUp(
              event(
                  JobType.SEND_PUSH.name(),
                  Map.of("contractToken", contract.getToken()),
                  renderFailure(ContractDocumentFailureCode.RENDER_FAILED)));
          listener.onJobGaveUp(
              event(
                  JobType.GENERATE_CONTRACT_PDF.name(),
                  Map.of(),
                  renderFailure(ContractDocumentFailureCode.RENDER_FAILED)));
        });

    assertThat(documents.findById(document.getId()).orElseThrow().getStatus())
        .isEqualTo(ContractDocumentStatus.PENDING);
  }

  private void gaveUp(String contractToken, ContractDocumentFailureCode code) {
    transactions.executeWithoutResult(
        status ->
            listener.onJobGaveUp(
                event(
                    JobType.GENERATE_CONTRACT_PDF.name(),
                    Map.of("contractToken", contractToken),
                    renderFailure(code))));
  }

  private static JobEvent.GaveUp event(
      String type, Map<String, Object> payload, Throwable failure) {
    return new JobEvent.GaveUp(type, "jobtoken0000000000000000000001", payload, failure, true);
  }

  private static Throwable renderFailure(ContractDocumentFailureCode code) {
    return new PermanentJobFailureException(
        "failed", new ContractDocumentRenderException(code, "failed", null));
  }

  private ContractDocumentModel newPendingDocument(ContractModel contract) {
    ContractDocumentModel document = new ContractDocumentModel();
    document.setContractId(contract.getId());
    document.setTemplate(template);
    document.setTermsSnapshot(TermsSnapshotFixtures.oneDependent());
    document.setStatus(ContractDocumentStatus.PENDING);
    document.setRenderJobToken("jobtoken" + contract.getId());
    return document;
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
    driver.setDisplayName(driver.getUser().getName());
    driver = drivers.save(driver);

    ClientDriverModel created = new ClientDriverModel();
    created.setClient(client);
    created.setDriver(driver);
    created.setOrigin(LinkOrigin.CLIENT_SEARCH);
    return links.save(created);
  }

  private ContractModel createContract(String token) {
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
}
