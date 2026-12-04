package br.com.vanep.contractsignature.controller;

import static br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.enums.ContractRefusalReason;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractsignature.SignatureFlowTestBase;
import br.com.vanep.job.model.JobModel;
import br.com.vanep.shared.SqlStatementCounter;
import br.com.vanep.signature.exception.SignatureProviderException;
import br.com.vanep.user.model.UserModel;
import jakarta.persistence.EntityManagerFactory;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

class ContractSignatureControllerTest extends SignatureFlowTestBase {

  private static final Instant SIGNED_AT = Instant.now().truncatedTo(ChronoUnit.SECONDS);
  private static final Duration DEADLINE = Duration.ofHours(48);

  @Autowired private WebApplicationContext context;
  @Autowired private EntityManagerFactory entityManagerFactory;

  private MockMvc mockMvc;
  private UserModel anaUser;
  private UserModel carlosUser;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    anaUser = ana.getUser();
    carlosUser = carlos.getUser();
  }

  @Test
  void eachPartyGetsTheLinkAndTheDeadlineOnlyOnTheirTurn() throws Exception {
    sendContract();
    ContractDocumentModel sent = findDocument();
    String clientDeadline = sent.getSignatureSentAt().plus(DEADLINE).toString();

    findLink(as(anaUser))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.url").value(sent.getSignatureClientUrl()))
        .andExpect(jsonPath("$.deadlineAt").value(clientDeadline));
    expectConflict(findLink(as(carlosUser)), "contract.signature.not_your_turn");
    findLink(admin("show_contract"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.url").value(sent.getSignatureClientUrl()));

    signAsClient();

    findLink(as(carlosUser))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.url").value(sent.getSignatureDriverUrl()))
        .andExpect(jsonPath("$.deadlineAt").value(SIGNED_AT.plus(DEADLINE).toString()));
    expectConflict(findLink(as(anaUser)), "contract.signature.not_your_turn");

    transaction.executeWithoutResult(
        status -> documents.markDriverSigned(findDocument().getId(), SIGNED_AT));
    expectConflict(findLink(as(carlosUser)), "contract.signature.not_your_turn");
    expectConflict(findLink(admin("show_contract")), "contract.signature.not_your_turn");
  }

  @Test
  void thereIsNoLinkBeforeTheSendingOrAfterTheContractIsClosed() throws Exception {
    expectConflict(findLink(as(anaUser)), "contract.signature.not_sent");

    sendContract();
    for (ContractStatus closed :
        new ContractStatus[] {ContractStatus.SIGNED, ContractStatus.CANCELLED}) {
      moveContractTo(closed);
      expectConflict(findLink(as(anaUser)), "contract.signature.not_awaiting");
    }
  }

  @Test
  void onlyThePartiesAndTheAdminReachTheLink() throws Exception {
    sendContract();
    UserModel bruno = createClient("Bruno Lima", "bruno@vanep.com", "12345678909").getUser();

    findLink(as(bruno)).andExpect(status().isForbidden());
    findLink(admin("list_contracts")).andExpect(status().isForbidden());
    mockMvc.perform(get(path("/signature-link"))).andExpect(status().isUnauthorized());
    mockMvc
        .perform(get("/api/contracts/unknown/signature-link").with(admin("show_contract")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("contract.not_found"));
  }

  @Test
  void theContractShowsWhereTheSigningStandsAndNeverALink() throws Exception {
    findContract(as(anaUser))
        .andExpect(jsonPath("$.signature.status").value("NOT_SENT"))
        .andExpect(jsonPath("$.signature.sentAt").value(nullValue()))
        .andExpect(jsonPath("$.signature.deadlineAt").value(nullValue()));

    sendContract();
    Instant sentAt = findDocument().getSignatureSentAt();
    findContract(as(anaUser))
        .andExpect(jsonPath("$.signature.status").value("AWAITING_CLIENT"))
        .andExpect(jsonPath("$.signature.sentAt").value(sentAt.toString()))
        .andExpect(jsonPath("$.signature.deadlineAt").value(sentAt.plus(DEADLINE).toString()))
        .andExpect(content().string(not(containsString("sign.example.com"))));

    signAsClient();
    findContract(as(anaUser))
        .andExpect(jsonPath("$.signature.status").value("AWAITING_DRIVER"))
        .andExpect(jsonPath("$.signature.clientSignedAt").value(SIGNED_AT.toString()))
        .andExpect(jsonPath("$.signature.deadlineAt").value(SIGNED_AT.plus(DEADLINE).toString()));

    moveContractTo(ContractStatus.SIGNED);
    findContract(as(anaUser))
        .andExpect(jsonPath("$.signature.status").value("SIGNED"))
        .andExpect(jsonPath("$.signature.deadlineAt").value(nullValue()));
  }

  @Test
  void theRefusalNoteIsShownOnlyToTheAdmin() throws Exception {
    sendContract();
    transaction.executeWithoutResult(
        status ->
            documents.markCancelled(
                findDocument().getId(),
                ContractCancelReason.CLIENT_REFUSED,
                ContractRefusalReason.OTHER,
                "Moving away",
                SIGNED_AT));
    moveContractTo(ContractStatus.CANCELLED);

    findContract(as(carlosUser))
        .andExpect(jsonPath("$.signature.status").value("CANCELLED"))
        .andExpect(jsonPath("$.signature.cancelReason").value("CLIENT_REFUSED"))
        .andExpect(jsonPath("$.signature.refusalReason").value("OTHER"))
        .andExpect(jsonPath("$.signature.refusalNote").value(nullValue()));
    findContract(admin("show_contract"))
        .andExpect(jsonPath("$.signature.refusalNote").value("Moving away"));
  }

  @Test
  void aContractWithoutDocumentHasNoSignature() throws Exception {
    jdbc.update("delete from contract_document");

    findContract(as(anaUser)).andExpect(jsonPath("$.signature").value(nullValue()));
  }

  @Test
  void theSignatureBlockCostsNoQueryPerContract() throws Exception {
    sendContract();
    SqlStatementCounter counter = new SqlStatementCounter(entityManagerFactory);
    long withOne = countListStatements(counter);

    ClientModel bruno = createClient("Bruno Lima", "bruno@vanep.com", "12345678909");
    ClientModel clara = createClient("Clara Dias", "clara@vanep.com", "98765432100");
    acceptContractOf(bruno);
    acceptContractOf(clara);
    sendContract();

    assertThat(countListStatements(counter)).isEqualTo(withOne);
  }

  @Test
  void theAdminRetriesASendingThatFailed() throws Exception {
    gateway.failWith(SignatureProviderException.ofAuthFailure("Wrong key", null));
    sendContract();

    findContract(as(anaUser))
        .andExpect(jsonPath("$.signature.status").value("SEND_FAILED"))
        .andExpect(jsonPath("$.signature.sendFailureCode").value(nullValue()));
    findContract(admin("show_contract"))
        .andExpect(jsonPath("$.signature.status").value("SEND_FAILED"))
        .andExpect(jsonPath("$.signature.sendFailureCode").value("PROVIDER_AUTH_FAILED"));
    expectConflict(findLink(as(anaUser)), "contract.signature.send_failed");

    gateway.recover();
    String failedToken = findDocument().getSignatureSendJobToken();

    retry(admin("update_contract")).andExpect(status().isAccepted());
    assertThat(sendJobs()).singleElement().satisfies(this::assertWaitsForTheProviderList);
    assertThat(sendJobs().getFirst().getToken()).isEqualTo(failedToken);
    findContract(admin("show_contract"))
        .andExpect(jsonPath("$.signature.status").value("NOT_SENT"))
        .andExpect(jsonPath("$.signature.sendFailureCode").value(nullValue()));
    expectConflict(findLink(as(anaUser)), "contract.signature.not_sent");
    expectConflict(retry(admin("update_contract")), "contract.signature.send_in_progress");

    runDueJobs();
    assertThat(gateway.createdRequests()).hasSize(1);
    expectConflict(retry(admin("update_contract")), "contract.signature.already_sent");
  }

  @Test
  void aPartySeesWhichEmailWasRejectedWhenTheProviderRefusesASignerEmail() throws Exception {
    gateway.failWith(
        SignatureProviderException.ofInvalidSignerEmail(
            "Autentique refused the request: validation (signers.0.email: format_is_invalid)",
            Set.of(0),
            null));
    sendContract();

    findContract(as(anaUser))
        .andExpect(jsonPath("$.signature.status").value("SEND_FAILED"))
        .andExpect(jsonPath("$.signature.sendFailureCode").value("INVALID_CLIENT_EMAIL"))
        .andExpect(jsonPath("$.signature.deadlineAt").value(nullValue()));
    findContract(as(carlosUser))
        .andExpect(jsonPath("$.signature.status").value("SEND_FAILED"))
        .andExpect(jsonPath("$.signature.sendFailureCode").value("INVALID_CLIENT_EMAIL"));
    findContract(admin("show_contract"))
        .andExpect(jsonPath("$.signature.status").value("SEND_FAILED"))
        .andExpect(jsonPath("$.signature.sendFailureCode").value("INVALID_CLIENT_EMAIL"));
    expectConflict(findLink(as(anaUser)), "contract.signature.send_failed");
  }

  @Test
  void aContractPrintedWithSigningOffIsSentOnlyByTheAdmin() throws Exception {
    printDocument();
    jdbc.update("delete from jobs");
    jdbc.update("update contract_document set signature_send_job_token = null");
    runDueJobs();
    assertThat(gateway.createdRequests()).isEmpty();

    retry(admin("update_contract")).andExpect(status().isAccepted());
    expectConflict(retry(admin("update_contract")), "contract.signature.send_in_progress");
    runDueJobs();

    assertThat(findDocument().getSignatureSentAt()).isNotNull();
  }

  @Test
  void theRetryIsRefusedWhenThereIsNothingToSend() throws Exception {
    expectConflict(retry(admin("update_contract")), "contract.document.not_ready");
    moveContractTo(ContractStatus.CANCELLED);
    expectConflict(retry(admin("update_contract")), "contract.signature.not_awaiting");

    retry(as(anaUser)).andExpect(status().isForbidden());
    retry(admin("show_contract")).andExpect(status().isForbidden());
    mockMvc.perform(post(path("/signature/retry"))).andExpect(status().isUnauthorized());
    mockMvc
        .perform(post("/api/contracts/unknown/signature/retry").with(admin("update_contract")))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("contract.not_found"));
    jdbc.update("delete from contract_document");
    retry(admin("update_contract"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("contract.document.not_found"));
  }

  private void assertWaitsForTheProviderList(JobModel job) {
    assertThat(job.getRunAt()).isAfter(Instant.now().plusSeconds(20));
  }

  private void signAsClient() {
    transaction.executeWithoutResult(
        status -> documents.markClientSigned(findDocument().getId(), SIGNED_AT));
  }

  private long countListStatements(SqlStatementCounter counter) {
    return counter.countStatements(
        () -> {
          try {
            mockMvc
                .perform(get("/api/contracts").with(admin("list_contracts")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].signature.status").value("AWAITING_CLIENT"));
          } catch (Exception exception) {
            throw new IllegalStateException(exception);
          }
        });
  }

  private ResultActions findContract(JwtRequestPostProcessor caller) throws Exception {
    return mockMvc.perform(get(path("")).with(caller)).andExpect(status().isOk());
  }

  private ResultActions findLink(JwtRequestPostProcessor caller) throws Exception {
    return mockMvc.perform(get(path("/signature-link")).with(caller));
  }

  private ResultActions retry(JwtRequestPostProcessor caller) throws Exception {
    return mockMvc.perform(post(path("/signature/retry")).with(caller));
  }

  private void expectConflict(ResultActions result, String code) throws Exception {
    result.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(code));
  }

  private String path(String suffix) {
    return "/api/contracts/" + contractToken + suffix;
  }

  private JwtRequestPostProcessor admin(String authority) {
    return jwt()
        .jwt(token -> token.subject("admin@vanep.com"))
        .authorities(new SimpleGrantedAuthority(authority));
  }
}
