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
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.enums.SignatureSendFailureCode;
import br.com.vanep.contractdocument.exception.ContractSignatureSendException;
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
import br.com.vanep.signature.enums.SignatureProvider;
import br.com.vanep.signature.exception.SignatureProviderException;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
@ExtendWith(OutputCaptureExtension.class)
class ContractSignatureSendFailureListenerTest {

  private static final String SEND_JOB_TOKEN = "sendjobtoken000000000000000001";

  @Autowired private ContractSignatureSendFailureListener listener;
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
  void marksUnsentDocumentWithClassifiedCodeAndLogsReason(CapturedOutput output) {
    ContractModel contract = createContract("invalidemailcontract00001");
    ContractDocumentModel document = documents.save(newReadyDocument(contract, SEND_JOB_TOKEN));

    gaveUp(
        contract.getToken(),
        SEND_JOB_TOKEN,
        new PermanentJobFailureException(
            "Autentique refused the request: validation (signers.0.email: format_is_invalid)",
            SignatureProviderException.ofInvalidSignerEmail(
                "Autentique refused the request: validation (signers.0.email: format_is_invalid)",
                Set.of(0),
                null)),
        true);

    ContractDocumentModel failed = documents.findById(document.getId()).orElseThrow();
    assertThat(failed.getSignatureSendFailureCode())
        .isEqualTo(SignatureSendFailureCode.INVALID_CLIENT_EMAIL);
    assertThat(failed.getSignatureSendFailedAt()).isNotNull();
    assertThat(failed.getUpdatedAt()).isEqualTo(failed.getSignatureSendFailedAt());
    assertThat(output)
        .contains("contract_signature_send_failed contract=" + contract.getToken())
        .contains("code=INVALID_CLIENT_EMAIL")
        .contains("permanent=true")
        .contains("signers.0.email: format_is_invalid");
  }

  @Test
  void classifiesEveryFailureKindAndUpdatesWhenReplayedJobFailsDifferently() {
    ContractModel contract = createContract("classifycontracttoken0001");
    ContractDocumentModel document = documents.save(newReadyDocument(contract, SEND_JOB_TOKEN));

    gaveUp(
        contract.getToken(),
        SEND_JOB_TOKEN,
        new PermanentJobFailureException(
            "driver email",
            SignatureProviderException.ofInvalidSignerEmail("driver email", Set.of(1), null)),
        true);
    assertThat(documents.findById(document.getId()).orElseThrow().getSignatureSendFailureCode())
        .isEqualTo(SignatureSendFailureCode.INVALID_DRIVER_EMAIL);

    gaveUp(
        contract.getToken(),
        SEND_JOB_TOKEN,
        new PermanentJobFailureException(
            "both emails",
            SignatureProviderException.ofInvalidSignerEmail("both emails", Set.of(0, 1), null)),
        true);
    assertThat(documents.findById(document.getId()).orElseThrow().getSignatureSendFailureCode())
        .isEqualTo(SignatureSendFailureCode.INVALID_SIGNER_EMAIL);

    gaveUp(
        contract.getToken(),
        SEND_JOB_TOKEN,
        SignatureProviderException.ofTransient("Timed out", null),
        false);
    assertThat(documents.findById(document.getId()).orElseThrow().getSignatureSendFailureCode())
        .isEqualTo(SignatureSendFailureCode.PROVIDER_UNAVAILABLE);

    gaveUp(
        contract.getToken(),
        SEND_JOB_TOKEN,
        new ContractSignatureSendException(
            SignatureSendFailureCode.DUPLICATE_DOCUMENT, "Unexpected provider documents"),
        true);
    assertThat(documents.findById(document.getId()).orElseThrow().getSignatureSendFailureCode())
        .isEqualTo(SignatureSendFailureCode.DUPLICATE_DOCUMENT);

    gaveUp(
        contract.getToken(),
        SEND_JOB_TOKEN,
        new PermanentJobFailureException(
            "401", SignatureProviderException.ofAuthFailure("Autentique answered 401", null)),
        true);
    assertThat(documents.findById(document.getId()).orElseThrow().getSignatureSendFailureCode())
        .isEqualTo(SignatureSendFailureCode.PROVIDER_AUTH_FAILED);

    gaveUp(
        contract.getToken(),
        SEND_JOB_TOKEN,
        new PermanentJobFailureException(
            "400", SignatureProviderException.ofPermanent("Bad request", null)),
        true);
    assertThat(documents.findById(document.getId()).orElseThrow().getSignatureSendFailureCode())
        .isEqualTo(SignatureSendFailureCode.PROVIDER_REJECTED);

    gaveUp(contract.getToken(), SEND_JOB_TOKEN, new IllegalStateException("unexpected"), false);
    assertThat(documents.findById(document.getId()).orElseThrow().getSignatureSendFailureCode())
        .isEqualTo(SignatureSendFailureCode.UNKNOWN);
  }

  @Test
  void ignoresStaleJobTokensAndAlreadySentDocuments() {
    ContractModel staleContract = createContract("stalecontracttoken0000001");
    ContractDocumentModel staleDoc =
        documents.save(newReadyDocument(staleContract, "newerjobtoken00000000000000002"));

    gaveUp(
        staleContract.getToken(),
        SEND_JOB_TOKEN,
        SignatureProviderException.ofInvalidSignerEmail("format_is_invalid", null),
        true);
    assertThat(documents.findById(staleDoc.getId()).orElseThrow().getSignatureSendFailedAt())
        .isNull();

    ContractModel sentContract = createContract("sentcontracttoken00000001");
    ContractDocumentModel sentDoc = documents.save(newReadyDocument(sentContract, SEND_JOB_TOKEN));
    transactions.executeWithoutResult(
        status ->
            documents.markSent(
                sentDoc.getId(),
                SignatureProvider.AUTENTIQUE,
                "provider-doc-1",
                true,
                "client-sig",
                "driver-sig",
                "https://sign.example.com/client",
                "https://sign.example.com/driver",
                Instant.parse("2027-01-11T12:00:00Z")));

    gaveUp(
        sentContract.getToken(),
        SEND_JOB_TOKEN,
        SignatureProviderException.ofInvalidSignerEmail("format_is_invalid", null),
        true);
    ContractDocumentModel stillSent = documents.findById(sentDoc.getId()).orElseThrow();
    assertThat(stillSent.getSignatureSendFailedAt()).isNull();
    assertThat(stillSent.getSignatureSendFailureCode()).isNull();
  }

  @Test
  void ignoresOtherJobTypesAndPayloadsWithoutContractToken() {
    ContractModel contract = createContract("otherjobcontracttoken0001");
    ContractDocumentModel document = documents.save(newReadyDocument(contract, SEND_JOB_TOKEN));

    transactions.executeWithoutResult(
        status -> {
          listener.onJobGaveUp(
              new JobEvent.GaveUp(
                  JobType.SEND_PUSH.name(),
                  SEND_JOB_TOKEN,
                  Map.of("contractToken", contract.getToken()),
                  SignatureProviderException.ofInvalidSignerEmail("format_is_invalid", null),
                  true));
          listener.onJobGaveUp(
              new JobEvent.GaveUp(
                  JobType.SEND_CONTRACT_FOR_SIGNATURE.name(),
                  SEND_JOB_TOKEN,
                  Map.of(),
                  SignatureProviderException.ofInvalidSignerEmail("format_is_invalid", null),
                  true));
        });

    assertThat(documents.findById(document.getId()).orElseThrow().getSignatureSendFailedAt())
        .isNull();
  }

  private void gaveUp(String contractToken, String jobToken, Throwable failure, boolean permanent) {
    transactions.executeWithoutResult(
        status ->
            listener.onJobGaveUp(
                new JobEvent.GaveUp(
                    JobType.SEND_CONTRACT_FOR_SIGNATURE.name(),
                    jobToken,
                    Map.of("contractToken", contractToken),
                    failure,
                    permanent)));
  }

  private ContractDocumentModel newReadyDocument(ContractModel contract, String sendJobToken) {
    ContractDocumentModel document = new ContractDocumentModel();
    document.setContractId(contract.getId());
    document.setTemplate(template);
    document.setTermsSnapshot(TermsSnapshotFixtures.oneDependent());
    document.setStatus(ContractDocumentStatus.READY);
    document.setRenderJobToken("renderjob" + contract.getId());
    document.setSignatureSendJobToken(sendJobToken);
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
