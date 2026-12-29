package br.com.vanep.contractdocument.controller;

import static br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.assistant.model.AssistantModel;
import br.com.vanep.assistant.repository.AssistantRepository;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.contractdocument.enums.ContractDocumentFailureCode;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.repository.ContractDocumentRepository;
import br.com.vanep.contractsignature.handler.SendContractForSignatureJobHandler;
import br.com.vanep.contracttemplate.service.PublishedContractTemplates;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.handler.JobHandlerRegistry;
import br.com.vanep.job.service.FailedJobService;
import br.com.vanep.job.service.JobService;
import br.com.vanep.job.worker.JobWorker;
import br.com.vanep.proposal.controller.ProposalControllerFixtures;
import br.com.vanep.proposal.dto.ProposalAcceptRequestDTO;
import br.com.vanep.proposal.service.ProposalService;
import br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures;
import br.com.vanep.shared.SqlStatementCounter;
import br.com.vanep.shared.hash.Sha256;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import br.com.vanep.vehicle.model.VehicleModel;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Locale;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.MessageSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class ContractDocumentControllerTest {

  @Autowired private WebApplicationContext context;
  @Autowired private ProposalService proposals;
  @Autowired private ContractRepository contracts;
  @Autowired private ContractDocumentRepository contractDocuments;
  @Autowired private AssistantRepository assistants;
  @Autowired private UserRepository users;
  @Autowired private JobService jobService;
  @Autowired private FailedJobService failedJobService;
  @Autowired private JobHandlerRegistry handlers;
  @Autowired private TransactionTemplate transaction;
  @Autowired private EntityManagerFactory entityManagerFactory;
  @Autowired private MessageSource messages;
  @Autowired private JdbcTemplate jdbc;

  private JobWorker worker;
  private MockMvc mockMvc;
  private ServiceRequestControllerFixtures fixtures;
  private ProposalControllerFixtures proposalFixtures;
  private ClientModel ana;
  private DriverModel carlos;
  private VehicleModel van;
  private UserModel anaUser;
  private UserModel carlosUser;
  private UserModel brunoUser;
  private UserModel joanaUser;
  private String contractToken;
  private ContractModel contract;

  @BeforeEach
  void setUp() {
    worker = new JobWorker(jobService, handlers, transaction, 10, Duration.ofMinutes(5));
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    fixtures = new ServiceRequestControllerFixtures(context);
    proposalFixtures = new ProposalControllerFixtures(context);
    ana = fixtures.createReadyClient("Ana Souza", "ana@vanep.com", "11144477735");
    anaUser = ana.getUser();
    brunoUser =
        fixtures.createReadyClient("Bruno Lima", "bruno@vanep.com", "12345678909").getUser();
    carlos = fixtures.createAvailableDriver("Carlos Lima", "carlos@vanep.com", "52998224725");
    carlosUser = carlos.getUser();
    joanaUser = fixtures.createAvailableDriver("Joana", "joana@vanep.com", "39053344705").getUser();
    DependentModel lucas =
        fixtures.createDependentGoingEveryWeekday(ana, "Lucas Souza", LocalDate.of(2016, 5, 4));
    van = proposalFixtures.createVehicle(carlos, "VAN1A23");
    proposalFixtures.publishContractTemplate();
    String requestToken = fixtures.sendRequest(ana, carlos, lucas);
    String proposalToken = proposalFixtures.sendProposal(carlos, requestToken, van, lucas);
    contractToken =
        proposals
            .accept(anaUser.getToken(), proposalToken, new ProposalAcceptRequestDTO(true), false)
            .contractToken();
    contract = contracts.findByToken(contractToken).orElseThrow();
  }

  @Test
  void documentIsPendingRightAfterAcceptAndBecomesReadyAfterWorkerRuns() throws Exception {
    mockMvc
        .perform(get("/api/contracts/" + contractToken).with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.document.status").value("PENDING"))
        .andExpect(jsonPath("$.document.templateType").value("CONTRACT"))
        .andExpect(jsonPath("$.document.templateVersion").value(1))
        .andExpect(jsonPath("$.document.pdfSha256").value(nullValue()))
        .andExpect(jsonPath("$.document.failureCode").doesNotExist())
        .andExpect(jsonPath("$.document.generatedAt").isNotEmpty());

    mockMvc
        .perform(get(document()).with(as(anaUser)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("contract.document.not_ready"));

    worker.runCycle();

    mockMvc
        .perform(get("/api/contracts/" + contractToken).with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.document.status").value("READY"))
        .andExpect(jsonPath("$.document.templateType").value("CONTRACT"))
        .andExpect(jsonPath("$.document.templateVersion").value(1))
        .andExpect(jsonPath("$.document.pdfSha256").value(matchesPattern("[0-9a-f]{64}")))
        .andExpect(jsonPath("$.document.failureCode").doesNotExist())
        .andExpect(jsonPath("$.document.generatedAt").isNotEmpty());
  }

  @Test
  void bothPartiesAndTheAdminDownloadThePdfThatMatchesTheHash() throws Exception {
    worker.runCycle();
    String hash =
        jdbc.queryForObject(
            "select pdf_sha256 from contract_document where contract_id = ?",
            String.class,
            contract.getId());
    for (JwtRequestPostProcessor caller :
        new JwtRequestPostProcessor[] {as(anaUser), as(carlosUser), admin("show_contract")}) {
      byte[] pdf =
          mockMvc
              .perform(get(document()).with(caller))
              .andExpect(status().isOk())
              .andExpect(content().contentType(MediaType.APPLICATION_PDF))
              .andReturn()
              .getResponse()
              .getContentAsByteArray();
      assertThat(Sha256.hexOf(pdf)).isEqualTo(hash);
    }
  }

  @Test
  void theDownloadIsNamedAfterThePartiesAndTheYear() throws Exception {
    worker.runCycle();
    mockMvc
        .perform(get(document()).with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(
            header()
                .string(
                    HttpHeaders.CONTENT_DISPOSITION,
                    "inline; filename=\"contrato-ana-souza-carlos-lima-"
                        + contract.getStartsOn().getYear()
                        + ".pdf\""));
  }

  @Test
  void documentDownloadReturnsConflictWhenFailedAndSummaryWorksInEveryDocumentStatus()
      throws Exception {
    mockMvc.perform(get(summary()).with(as(anaUser))).andExpect(status().isOk());

    markCurrentDocumentFailed();

    mockMvc
        .perform(get("/api/contracts/" + contractToken).with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.document.status").value("FAILED"))
        .andExpect(jsonPath("$.document.pdfSha256").value(nullValue()))
        .andExpect(jsonPath("$.document.failureCode").doesNotExist());

    mockMvc
        .perform(get(document()).with(as(anaUser)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("contract.document.not_ready"));

    mockMvc.perform(get(summary()).with(as(anaUser))).andExpect(status().isOk());
  }

  @Test
  void thirdPartiesAreRefused() throws Exception {
    UserModel assistantUser = createAssistantUserFor(carlos);
    mockMvc.perform(get(document()).with(as(brunoUser))).andExpect(status().isForbidden());
    mockMvc.perform(get(document()).with(as(joanaUser))).andExpect(status().isForbidden());
    mockMvc.perform(get(document()).with(as(assistantUser))).andExpect(status().isForbidden());
    mockMvc
        .perform(get(document()).with(admin("list_contracts")))
        .andExpect(status().isForbidden());
    mockMvc.perform(get(summary()).with(as(brunoUser))).andExpect(status().isForbidden());
    mockMvc.perform(get(summary()).with(as(joanaUser))).andExpect(status().isForbidden());
    mockMvc.perform(get(summary()).with(as(assistantUser))).andExpect(status().isForbidden());
    mockMvc.perform(get(summary()).with(admin("list_contracts"))).andExpect(status().isForbidden());
    mockMvc.perform(post(retry()).with(as(assistantUser))).andExpect(status().isForbidden());
    mockMvc
        .perform(get("/api/contracts?documentStatus=FAILED").with(as(anaUser)))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(get("/api/contracts?documentStatus=FAILED").with(as(carlosUser)))
        .andExpect(status().isForbidden());
    mockMvc.perform(get(document())).andExpect(status().isUnauthorized());
    mockMvc.perform(get(summary())).andExpect(status().isUnauthorized());
  }

  @Test
  void anUnknownContractIsNotFoundForTheAdmin() throws Exception {
    mockMvc
        .perform(get("/api/contracts/unknown/document").with(admin("show_contract")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("contract.not_found"));
  }

  @Test
  void aContractCreatedByTheAdminHasNoDocument() throws Exception {
    String token = createAdminContract(ContractStatus.ENDED).getToken();

    for (String path : new String[] {"/document", "/summary"}) {
      mockMvc
          .perform(get("/api/contracts/" + token + path).with(as(anaUser)))
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.code").value("contract.document.not_found"))
          .andExpect(jsonPath("$.detail").value(message("contract.document.not_found")));
    }
    mockMvc
        .perform(get("/api/contracts/" + token).with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.document").doesNotExist());
  }

  @Test
  void theSummaryHidesTheVanFromTheClientUntilBothSign() throws Exception {
    mockMvc
        .perform(get(summary()).with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.vehicle").value(nullValue()));

    jdbc.update("update contract set status = 'SIGNED' where id = ?", contract.getId());

    mockMvc
        .perform(get(summary()).with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.vehicle.plate").value("VAN1A23"));
  }

  @Test
  void theSummaryRepeatsTheContractTermsAndHighlightsTheClauses() throws Exception {
    worker.runCycle();
    mockMvc
        .perform(get(summary()).with(as(carlosUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.driverName").value("Carlos Lima"))
        .andExpect(jsonPath("$.vehicle.plate").value("VAN1A23"))
        .andExpect(jsonPath("$.items[0].dependentName").value("Lucas Souza"))
        .andExpect(jsonPath("$.totalAmount").value(contract.getTotalAmount().doubleValue()))
        .andExpect(jsonPath("$.installments").value(contract.getInstallments()))
        .andExpect(jsonPath("$.dueDay").value(contract.getDueDay()))
        .andExpect(jsonPath("$.clauses[0].key").value("INSTALLMENTS"))
        .andExpect(
            jsonPath("$.clauses[0].text").value(message("contract.summary.v1.installments.text")))
        .andExpect(jsonPath("$.clauses[1].key").value("LATE_PAYMENT"))
        .andExpect(jsonPath("$.clauses[2].key").value("CANCELLATION"))
        .andExpect(
            jsonPath("$.clauses[2].text")
                .value(message("contract.summary.v1.cancellation.NOTICE_30_DAYS.text")))
        .andExpect(jsonPath("$.clauses[3].key").value("ADJUSTMENT"))
        .andExpect(jsonPath("$.clauses[4].key").value("WITHDRAWAL"))
        .andExpect(jsonPath("$.clauses[5].key").value("ENROLLMENT_FEE"))
        .andExpect(
            jsonPath("$.clauses[5].title")
                .value(message("contract.summary.v1.enrollment_fee.title")));
  }

  @Test
  void adminCanRetryFailedDocumentAndWorkerBringsItToReady() throws Exception {
    jdbc.update("update contract_template set body_sha256 = ? where version = 1", "0".repeat(64));
    worker.runCycle();

    mockMvc
        .perform(get("/api/contracts/" + contractToken).with(admin("show_contract")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.document.status").value("FAILED"));

    jdbc.update(
        "update contract_template set body_sha256 = ? where version = 1",
        PublishedContractTemplates.contractV1().getBodySha256());

    mockMvc
        .perform(post(retry()).with(admin("update_contract")))
        .andExpect(status().isAccepted())
        .andExpect(jsonPath("$.status").value("PENDING"))
        .andExpect(jsonPath("$.templateType").value("CONTRACT"))
        .andExpect(jsonPath("$.templateVersion").value(1))
        .andExpect(jsonPath("$.pdfSha256").value(nullValue()));

    worker.runCycle();

    mockMvc
        .perform(get("/api/contracts/" + contractToken).with(admin("show_contract")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.document.status").value("READY"))
        .andExpect(jsonPath("$.document.pdfSha256").value(matchesPattern("[0-9a-f]{64}")));
  }

  @Test
  void retryChecksStatusAuthorizationAndMissingDocument() throws Exception {
    mockMvc.perform(post(retry())).andExpect(status().isUnauthorized());
    mockMvc.perform(post(retry()).with(as(anaUser))).andExpect(status().isForbidden());
    mockMvc.perform(post(retry()).with(as(carlosUser))).andExpect(status().isForbidden());
    mockMvc.perform(post(retry()).with(admin("show_contract"))).andExpect(status().isForbidden());

    mockMvc
        .perform(post(retry()).with(admin("update_contract")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("contract.document.render_in_progress"));

    worker.runCycle();

    mockMvc
        .perform(post(retry()).with(admin("update_contract")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("contract.document.already_ready"));

    String adminContractToken = createAdminContract(ContractStatus.ENDED).getToken();
    mockMvc
        .perform(
            post("/api/contracts/" + adminContractToken + "/document/retry")
                .with(admin("update_contract")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("contract.document.not_found"));

    mockMvc
        .perform(post("/api/contracts/unknown/document/retry").with(admin("update_contract")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("contract.not_found"));
  }

  @Test
  void adminFiltersContractsByDocumentStatus() throws Exception {
    // First contract stays READY after worker runs.
    worker.runCycle();

    // Second contract stays PENDING (worker does not run after it).
    ClientModel clara = fixtures.createReadyClient("Clara Dias", "clara@vanep.com", "98765432100");
    DependentModel davi =
        fixtures.createDependentGoingEveryWeekday(clara, "Davi Dias", LocalDate.of(2017, 6, 1));
    String reqPending = fixtures.sendRequest(clara, carlos, davi);
    String propPending = proposalFixtures.sendProposal(carlos, reqPending, van, davi);
    String pendingToken =
        proposals
            .accept(
                clara.getUser().getToken(), propPending, new ProposalAcceptRequestDTO(true), false)
            .contractToken();

    // Third contract becomes FAILED.
    ClientModel paulo = fixtures.createReadyClient("Paulo Nunes", "paulo@vanep.com", "34567890123");
    DependentModel bia =
        fixtures.createDependentGoingEveryWeekday(paulo, "Bia Nunes", LocalDate.of(2018, 7, 2));
    String reqFailed = fixtures.sendRequest(paulo, carlos, bia);
    String propFailed = proposalFixtures.sendProposal(carlos, reqFailed, van, bia);
    String failedToken =
        proposals
            .accept(
                paulo.getUser().getToken(), propFailed, new ProposalAcceptRequestDTO(true), false)
            .contractToken();
    ContractModel failedContract = contracts.findByToken(failedToken).orElseThrow();
    Long failedDocId =
        contractDocuments.findByContractId(failedContract.getId()).orElseThrow().getId();
    jdbc.update(
        "update contract_document set status = 'FAILED', failure_code = ?, failed_at = ? where id = ?",
        ContractDocumentFailureCode.RENDER_FAILED.name(),
        java.sql.Timestamp.from(Instant.now()),
        failedDocId);

    // Fourth contract created by admin (no document).
    createAdminContract(ContractStatus.ENDED);

    mockMvc
        .perform(get("/api/contracts?documentStatus=READY").with(admin("list_contracts")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].token").value(contractToken))
        .andExpect(jsonPath("$.content[0].document.status").value("READY"));

    mockMvc
        .perform(get("/api/contracts?documentStatus=PENDING").with(admin("list_contracts")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].token").value(pendingToken))
        .andExpect(jsonPath("$.content[0].document.status").value("PENDING"));

    mockMvc
        .perform(get("/api/contracts?documentStatus=FAILED").with(admin("list_contracts")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].token").value(failedToken))
        .andExpect(jsonPath("$.content[0].document.status").value("FAILED"));

    mockMvc
        .perform(get("/api/contracts").with(admin("list_contracts")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(4));

    mockMvc
        .perform(get("/api/contracts?documentStatus=INVALID").with(admin("list_contracts")))
        .andExpect(status().isBadRequest());
  }

  @Test
  void documentStatusFilterPaginatesAndExcludesSoftDeletedContracts() throws Exception {
    worker.runCycle();

    ClientModel secondClient =
        fixtures.createReadyClient("Helena Luz", "helena@vanep.com", "98765432100");
    DependentModel dep2 =
        fixtures.createDependentGoingEveryWeekday(
            secondClient, "Mateus Luz", LocalDate.of(2017, 6, 1));
    String prop2 =
        proposalFixtures.sendProposal(
            carlos, fixtures.sendRequest(secondClient, carlos, dep2), van, dep2);
    proposals.accept(
        secondClient.getUser().getToken(), prop2, new ProposalAcceptRequestDTO(true), false);

    ClientModel thirdClient =
        fixtures.createReadyClient("Vitor Melo", "vitor@vanep.com", "34567890123");
    DependentModel dep3 =
        fixtures.createDependentGoingEveryWeekday(
            thirdClient, "Sofia Melo", LocalDate.of(2018, 7, 2));
    String prop3 =
        proposalFixtures.sendProposal(
            carlos, fixtures.sendRequest(thirdClient, carlos, dep3), van, dep3);
    String deletedToken =
        proposals
            .accept(
                thirdClient.getUser().getToken(), prop3, new ProposalAcceptRequestDTO(true), false)
            .contractToken();
    worker.runCycle();

    contracts.delete(contracts.findByToken(deletedToken).orElseThrow());

    mockMvc
        .perform(get("/api/contracts?documentStatus=READY&size=1").with(admin("list_contracts")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(2))
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].document.status").value("READY"));
  }

  @Test
  void retryReturnsConflictCleanlyWhenAutomaticReplayAlreadyRequeuedSameJob() throws Exception {
    jdbc.update("update contract_template set body_sha256 = ? where version = 1", "0".repeat(64));
    worker.runCycle();
    jdbc.update(
        "update contract_template set body_sha256 = ? where version = 1",
        PublishedContractTemplates.contractV1().getBodySha256());

    // Simulate FailedJobReplayer putting the job back in jobs while the document is still FAILED.
    jdbc.update(
        "update failed_jobs set permanent = false, retry_at = ?",
        java.sql.Timestamp.from(Instant.now().minusSeconds(60)));
    assertThat(failedJobService.replayFailedJobs(10)).isEqualTo(1);

    mockMvc
        .perform(post(retry()).with(admin("update_contract")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("contract.document.render_in_progress"));
  }

  @Test
  void listingContractsWithDocumentsDoesNotTriggerNPlusOneQueries() throws Exception {
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    String linkToken = contract.getClientDriver().getToken();

    mockMvc
        .perform(get("/api/client-drivers/" + linkToken + "/contracts").with(as(anaUser)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].document.status").value("PENDING"))
        .andExpect(jsonPath("$[0].document.pdfSha256").value(nullValue()));

    long adminBefore =
        countGet(counter, "/api/contracts?documentStatus=PENDING", admin("list_contracts"));
    long linkBefore =
        countGet(counter, "/api/client-drivers/" + linkToken + "/contracts", as(anaUser));

    for (int i = 0; i < 2; i++) {
      ClientModel extraClient =
          fixtures.createReadyClient(
              "Extra Client " + i,
              "extra" + i + "@vanep.com",
              i == 0 ? "98765432100" : "34567890123");
      DependentModel extraDependent =
          fixtures.createDependentGoingEveryWeekday(
              extraClient, "Child " + i, LocalDate.of(2017, 4, 1 + i));
      String req = fixtures.sendRequest(extraClient, carlos, extraDependent);
      String prop = proposalFixtures.sendProposal(carlos, req, van, extraDependent);
      proposals.accept(
          extraClient.getUser().getToken(), prop, new ProposalAcceptRequestDTO(true), false);
    }

    long adminAfter =
        countGet(counter, "/api/contracts?documentStatus=PENDING", admin("list_contracts"));
    assertThat(adminAfter).isEqualTo(adminBefore);

    // Add 2 more contracts with documents on the same client-driver link.
    for (int i = 0; i < 2; i++) {
      ContractModel extra = createAdminContract(ContractStatus.ENDED);
      ContractDocumentModel existing =
          contractDocuments.findByContractId(contract.getId()).orElseThrow();
      ContractDocumentModel doc = new ContractDocumentModel();
      doc.setContractId(extra.getId());
      doc.setTemplate(existing.getTemplate());
      doc.setTermsSnapshot(existing.getTermsSnapshot());
      doc.setStatus(ContractDocumentStatus.PENDING);
      doc.setRenderJobToken("extra-link-job-" + i);
      contractDocuments.save(doc);
    }

    long linkAfter =
        countGet(counter, "/api/client-drivers/" + linkToken + "/contracts", as(anaUser));
    assertThat(linkAfter).isEqualTo(linkBefore);
  }

  @Test
  void withSigningOffNothingIsSentAndTheContractWaits() throws Exception {
    worker.runCycle();
    assertThat(jdbc.queryForObject("select count(*) from jobs", Long.class)).isZero();
    mockMvc
        .perform(get("/api/contracts/" + contractToken).with(as(anaUser)))
        .andExpect(jsonPath("$.signature.status").value("NOT_SENT"));
    mockMvc
        .perform(get("/api/contracts/" + contractToken + "/signature-link").with(as(anaUser)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("contract.signature.disabled"));
    mockMvc
        .perform(
            post("/api/contracts/" + contractToken + "/signature/retry")
                .with(admin("update_contract")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("contract.signature.disabled"));

    // A sending requested before signing was switched off.
    transaction.executeWithoutResult(
        status ->
            jobService.enqueue(
                JobType.SEND_CONTRACT_FOR_SIGNATURE,
                new SendContractForSignatureJobHandler.Payload(contractToken)));
    worker.runCycle();
    assertThat(jdbc.queryForObject("select count(*) from jobs", Long.class)).isZero();

    mockMvc
        .perform(
            patch("/api/contracts/" + contractToken)
                .with(admin("update_contract"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\": \"SIGNED\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("contract.signature.required"));
  }

  private long countGet(SqlStatementCounter counter, String path, JwtRequestPostProcessor caller) {
    return counter.countStatements(
        () -> {
          try {
            mockMvc.perform(get(path).with(caller)).andExpect(status().isOk());
          } catch (Exception e) {
            throw new IllegalStateException(e);
          }
        });
  }

  private UserModel createAssistantUserFor(DriverModel driver) {
    UserModel user = new UserModel();
    user.setType(UserType.ASSISTANT);
    user.setName("Monitora Carla");
    user.setEmail("monitora@vanep.com");
    user.setDocument("61547283901");
    user.setVerified(true);
    user.setTermsAcceptedAt(Instant.now());
    user = users.save(user);
    AssistantModel assistant = new AssistantModel();
    assistant.setDriver(driver);
    assistant.setUser(user);
    assistants.save(assistant);
    return user;
  }

  private void markCurrentDocumentFailed() {
    Long docId = contractDocuments.findByContractId(contract.getId()).orElseThrow().getId();
    jdbc.update(
        "update contract_document set status = 'FAILED', failure_code = ?, failed_at = ? where id = ?",
        ContractDocumentFailureCode.RENDER_FAILED.name(),
        java.sql.Timestamp.from(Instant.now()),
        docId);
  }

  private ContractModel createAdminContract(ContractStatus status) {
    ContractModel adminContract = new ContractModel();
    adminContract.setClientDriver(contract.getClientDriver());
    adminContract.setStatus(status);
    adminContract.setStartsOn(LocalDate.of(2025, 2, 1));
    adminContract.setEndsOn(LocalDate.of(2025, 12, 15));
    adminContract.setTotalAmount(new BigDecimal("4200.00"));
    adminContract.setInstallments(12);
    adminContract.setDueDay(5);
    return contracts.save(adminContract);
  }

  private String document() {
    return "/api/contracts/" + contractToken + "/document";
  }

  private String summary() {
    return "/api/contracts/" + contractToken + "/summary";
  }

  private String retry() {
    return "/api/contracts/" + contractToken + "/document/retry";
  }

  private String message(String key) {
    return messages.getMessage(key, null, Locale.forLanguageTag("pt-BR"));
  }

  private JwtRequestPostProcessor admin(String authority) {
    return jwt()
        .jwt(token -> token.subject("admin@vanep.com"))
        .authorities(new SimpleGrantedAuthority(authority));
  }
}
