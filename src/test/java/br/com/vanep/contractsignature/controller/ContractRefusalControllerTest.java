package br.com.vanep.contractsignature.controller;

import static br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractdocument.enums.ContractRefusalReason;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractsignature.SignatureFlowTestBase;
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.contractsignature.handler.ReconcileContractSignatureJobHandler;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.signature.exception.SignatureProviderException;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

@RecordApplicationEvents
class ContractRefusalControllerTest extends SignatureFlowTestBase {

  private final Instant signedAt =
      Instant.now().minus(Duration.ofMinutes(10)).truncatedTo(ChronoUnit.SECONDS);

  @Autowired private WebApplicationContext context;
  @Autowired private JsonMapper jsonMapper;
  @Autowired private ApplicationEvents applicationEvents;

  private MockMvc mockMvc;
  private UserModel client;
  private UserModel driver;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    client = ana.getUser();
    driver = carlos.getUser();
  }

  @ParameterizedTest
  @EnumSource(ContractRefusalReason.class)
  void eachRoleRefusesOnlyWithItsOwnReasons(ContractRefusalReason reason) throws Exception {
    for (UserModel caller : new UserModel[] {client, driver}) {
      UserType role = caller == client ? UserType.CLIENT : UserType.DRIVER;
      if (!reason.isAllowedFor(role)) {
        refuse(caller, reason.name(), "A note")
            .andExpect(status().isUnprocessableContent())
            .andExpect(jsonPath("$.code").value("contract.refusal.reason_not_allowed"));
        assertNothingChanged();
        continue;
      }
      refuse(caller, reason.name(), "A note")
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.status").value("CANCELLED"))
          .andExpect(jsonPath("$.signature.cancelReason").value(role + "_REFUSED"))
          .andExpect(jsonPath("$.signature.refusalReason").value(reason.name()))
          .andExpect(jsonPath("$.signature.refusalNote").value(nullValue()));
      assertThat(findDocument().getRefusalNote())
          .isEqualTo(reason == ContractRefusalReason.OTHER ? "A note" : null);
      jdbc.update(
          "update contract_document set cancel_reason = null, cancelled_at = null,"
              + " refusal_reason = null, refusal_note = null");
      moveContractTo(ContractStatus.AWAITING_SIGNATURES);
    }
  }

  @Test
  void otherNeedsANoteOfUpTo280Characters() throws Exception {
    for (String blank : new String[] {null, "  "}) {
      refuse(client, "OTHER", blank)
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.code").value("contract.refusal.note_required"));
    }
    refuse(client, "OTHER", "a".repeat(281)).andExpect(status().isBadRequest());
    refuse(client, null, "A note").andExpect(status().isBadRequest());
    assertNothingChanged();

    refuse(client, "OTHER", "a".repeat(280)).andExpect(status().isOk());
  }

  @Test
  void refusingASentContractCancelsItAlsoAtTheProvider() throws Exception {
    sendContract();

    refuse(driver, "NO_SEATS", null).andExpect(status().isOk());

    ContractDocumentModel document = findDocument();
    assertThat(document.getCancelReason()).isEqualTo(ContractCancelReason.DRIVER_REFUSED);
    assertThat(document.getCancelledAt()).isNotNull();
    assertThat(applicationEvents.stream(ContractSignatureEvent.class))
        .containsExactly(
            new ContractSignatureEvent.Cancelled(
                contractToken,
                ContractCancelReason.DRIVER_REFUSED,
                ContractRefusalReason.NO_SEATS));
    runDueJobs();
    assertThat(gateway.isCancelled(document.getSignatureProviderDocumentId())).isTrue();
  }

  @Test
  void refusingBeforeTheSendingLeavesNothingToCancelOrSend() throws Exception {
    printDocument();

    refuse(client, "NO_LONGER_NEEDED", null).andExpect(status().isOk());
    runDueJobs();

    assertThat(gateway.createdRequests()).isEmpty();
    assertThat(findJobs(JobType.CANCEL_SIGNATURE_DOCUMENT)).isEmpty();
  }

  @Test
  void aRefusalDuringTheSendingWaitsAndCancelsTheNewDocument() throws Exception {
    printDocument();
    AtomicReference<CompletableFuture<Void>> refusal = new AtomicReference<>();
    gateway.runDuringCreate(
        () -> {
          refusal.set(CompletableFuture.runAsync(this::refuseAsClient));
          CompletableFuture.runAsync(
                  () -> {},
                  CompletableFuture.delayedExecutor(300, TimeUnit.MILLISECONDS, Runnable::run))
              .join();
        });

    runDueJobs();
    refusal.get().join();

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.CANCELLED);
    runDueJobs();
    assertThat(gateway.isCancelled(findProviderId(contractToken))).isTrue();
  }

  @Test
  void aRefusalDoesNotWaitForASlowReading() throws Exception {
    sendContract();
    gateway.runDuringNextFind(
        () ->
            CompletableFuture.runAsync(this::refuseAsClient)
                .orTimeout(10, TimeUnit.SECONDS)
                .join());
    transaction.executeWithoutResult(
        status ->
            jobService.enqueue(
                JobType.RECONCILE_CONTRACT_SIGNATURE,
                new ReconcileContractSignatureJobHandler.Payload(findProviderId(contractToken))));

    runDueJobs();

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.CANCELLED);
    assertThat(findDocument().getCancelReason()).isEqualTo(ContractCancelReason.CLIENT_REFUSED);
    assertThat(findJobs(JobType.RECONCILE_CONTRACT_SIGNATURE)).isEmpty();
  }

  @Test
  void whoSignedCannotRefuseButTheOtherPartyCan() throws Exception {
    sendContract();
    signAsClient(signedAt);

    expectProblem(refuse(client, "NO_LONGER_NEEDED", null), 409, "contract.refusal.already_signed");
    assertThat(findDocument().getSignatureClientSignedAt()).isEqualTo(signedAt);
    gateway.failWith(SignatureProviderException.ofTransient("Down", null));
    expectProblem(refuse(client, "NO_LONGER_NEEDED", null), 409, "contract.refusal.already_signed");
    gateway.recover();

    refuse(driver, "NO_SEATS", null).andExpect(status().isOk());
  }

  @Test
  void aRefusalAfterBothSignedIsDeniedAndTheContractBecomesSigned() throws Exception {
    sendContract();
    signAsClient(signedAt);
    signAsDriver(signedAt);

    expectProblem(refuse(driver, "NO_SEATS", null), 409, "contract.refusal.already_signed");
    runDueJobs();

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.SIGNED);
  }

  @Test
  void aDocumentVanepLostTrackOfIsNotCancelledAfterBothSigned() throws Exception {
    String lost = sendContractLosingTheAnswer();
    gateway.failWith(SignatureProviderException.ofTransient("Down", null));
    expectProblem(
        refuse(client, "NO_LONGER_NEEDED", null), 503, "contract.signature.provider_unavailable");
    gateway.recover();
    signBothOnlyAtTheProvider(lost, signedAt);

    expectProblem(refuse(client, "NO_LONGER_NEEDED", null), 409, "contract.refusal.already_signed");

    runDueJobs();
    runDueJobs();
    runDueJobs();
    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.SIGNED);
    assertThat(gateway.isCancelled(lost)).isFalse();
  }

  @Test
  void aDocumentVanepLostTrackOfIsCancelledWhileASignatureIsMissing() throws Exception {
    String lost = sendContractLosingTheAnswer();
    gateway.sign(lost, ana.getUser().getEmail(), signedAt);

    refuse(client, "NO_LONGER_NEEDED", null).andExpect(status().isOk());

    runDueJobs();
    assertThat(gateway.isCancelled(lost)).isTrue();
  }

  @Test
  void withoutAnAnswerFromTheProviderNothingChanges() throws Exception {
    sendContract();
    gateway.failWith(SignatureProviderException.ofTransient("Down", null));
    expectUnavailable();

    gateway.recover();
    gateway.delete(findProviderId(contractToken));
    expectUnavailable();
  }

  @ParameterizedTest
  @EnumSource(names = {"SIGNED", "CANCELLED", "ACTIVE"})
  void onlyAContractAwaitingSignaturesIsRefused(ContractStatus closed) throws Exception {
    moveContractTo(closed);

    expectProblem(refuse(client, "NO_LONGER_NEEDED", null), 409, "contract.signature.not_awaiting");
  }

  @Test
  void onlyThePartiesRefuse() throws Exception {
    UserModel bruno = createClient("Bruno Lima", "bruno@vanep.com", "12345678909").getUser();

    refuse(bruno, "NO_LONGER_NEEDED", null).andExpect(status().isForbidden());
    mockMvc.perform(post(path())).andExpect(status().isUnauthorized());
  }

  @Test
  void aNewNegotiationStartsAfterTheRefusal() throws Exception {
    refuse(client, "WRONG_CONTRACT_DATA", null).andExpect(status().isOk());
    assertThat(jdbc.queryForObject("select status from service_request", String.class))
        .isEqualTo("CONVERTED");

    assertThat(acceptContractOf(ana)).isNotEqualTo(contractToken);
  }

  private void expectUnavailable() throws Exception {
    expectProblem(refuse(driver, "NO_SEATS", null), 503, "contract.signature.provider_unavailable");
    assertNothingChanged();
  }

  private void assertNothingChanged() {
    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.AWAITING_SIGNATURES);
    assertThat(findDocument().getCancelReason()).isNull();
  }

  private void refuseAsClient() {
    try {
      refuse(client, "NO_LONGER_NEEDED", null).andExpect(status().isOk());
    } catch (Exception unexpected) {
      throw new IllegalStateException(unexpected);
    }
  }

  private void expectProblem(ResultActions result, int status, String code) throws Exception {
    result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
  }

  private ResultActions refuse(UserModel caller, String reason, String note) throws Exception {
    Map<String, String> body = new HashMap<>();
    body.put("reason", reason);
    body.put("note", note);
    return mockMvc.perform(
        post(path())
            .with(as(caller))
            .contentType(MediaType.APPLICATION_JSON)
            .content(jsonMapper.writeValueAsString(body)));
  }

  private String path() {
    return "/api/contracts/" + contractToken + "/refuse";
  }
}
