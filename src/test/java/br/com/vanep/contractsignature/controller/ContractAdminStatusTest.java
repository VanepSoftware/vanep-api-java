package br.com.vanep.contractsignature.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.event.ContractTermEvent;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractsignature.SignatureFlowTestBase;
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.signature.exception.SignatureProviderException;
import br.com.vanep.trip.service.TripService;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@RecordApplicationEvents
@ExtendWith(OutputCaptureExtension.class)
class ContractAdminStatusTest extends SignatureFlowTestBase {

  private final Instant signedAt =
      Instant.now().minus(Duration.ofMinutes(10)).truncatedTo(ChronoUnit.SECONDS);

  @Autowired private WebApplicationContext context;
  @Autowired private ApplicationEvents applicationEvents;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  // The contract's PDF is still pending: the refusal comes before any other check.
  @Test
  void theAdminDoesNotSignAGeneratedContract() throws Exception {
    expectProblem(changeTo("SIGNED"), 409, "contract.signature.required");
    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.AWAITING_SIGNATURES);
  }

  @Test
  void aContractWithoutDocumentIsOnlyCancelled() throws Exception {
    jdbc.update("delete from contract_document");

    expectProblem(changeTo("SIGNED"), 409, "contract.signature.required");
    changeTo("CANCELLED").andExpect(status().isOk());

    assertThat(applicationEvents.stream(ContractSignatureEvent.class)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(strings = {"SIGNED", "CANCELLED"})
  void anUnknownContractIsNotFound(String status) throws Exception {
    expectProblem(mockMvc.perform(patchStatus("unknown", status)), 404, "contract.not_found");
  }

  @Test
  void cancellingASentContractCancelsItAlsoAtTheProvider() throws Exception {
    sendContract();

    cancel();

    assertThat(applicationEvents.stream(ContractSignatureEvent.class))
        .containsExactly(
            new ContractSignatureEvent.Cancelled(
                contractToken, ContractCancelReason.ADMIN_CANCELLED, null));
    runDueJobs();
    assertThat(gateway.isCancelled(findProviderId(contractToken))).isTrue();
    expectProblem(changeTo("CANCELLED"), 409, "contract.status.invalid_transition");
  }

  @Test
  void aContractOutForSignatureIsDeletedOnlyAfterItIsCancelled() throws Exception {
    sendContract();
    expectProblem(delete(contractToken), 409, "contract.signature.cancel_first");
    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.AWAITING_SIGNATURES);

    cancel();
    String providerId = findProviderId(contractToken);
    delete(contractToken).andExpect(status().isNoContent());

    assertThat(contracts.findByToken(contractToken)).isEmpty();
    runDueJobs();
    assertThat(gateway.isCancelled(providerId)).isTrue();
    expectProblem(delete(contractToken), 404, "contract.not_found");
  }

  @Test
  void aContractNotSentYetIsDeleted() throws Exception {
    delete(contractToken).andExpect(status().isNoContent());
  }

  @Test
  void aDeletionDuringTheSendingWaitsAndIsRefused() throws Exception {
    printDocument();
    jdbc.update("update contract_document set signature_send_job_token = null");
    AtomicReference<CompletableFuture<Integer>> deletion = new AtomicReference<>();
    gateway.runDuringCreate(
        () -> {
          deletion.set(CompletableFuture.supplyAsync(() -> findDeletionStatus()));
          CompletableFuture.runAsync(
                  () -> {},
                  CompletableFuture.delayedExecutor(300, TimeUnit.MILLISECONDS, Runnable::run))
              .join();
        });

    runDueJobs();

    assertThat(deletion.get().join()).isEqualTo(409);
    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.AWAITING_SIGNATURES);
  }

  @Test
  void aProviderDocumentThatCannotBeCancelledIsAnErrorInTheLog(CapturedOutput output)
      throws Exception {
    sendContract();
    cancel();
    gateway.failWith(SignatureProviderException.ofPermanent("Wrong key", null));

    runDueJobs();

    assertThat(output)
        .contains(
            "contract_signature_cancellation_failed contract="
                + contractToken
                + " document="
                + findProviderId(contractToken)
                + " permanent=true");
  }

  @Test
  void aContractBothPartiesJustSignedIsNotCancelled() throws Exception {
    sendContract();
    // Signed just now: the final files are fetched a minute later.
    Instant justNow = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    signAsClient(justNow);
    signAsDriver(justNow);

    expectProblem(changeTo("CANCELLED"), 409, "contract.signature.already_signed");
    // Again while the final files are on their way.
    expectProblem(changeTo("CANCELLED"), 409, "contract.signature.already_signed");
    // An older signature stands for the minute that passes before the files are fetched.
    signAsDriver(signedAt);
    runDueJobs();

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.SIGNED);
  }

  @Test
  void aSignedContractCanStillBeCancelled() throws Exception {
    sendContract();
    moveContractTo(ContractStatus.SIGNED);

    cancel();
    assertThat(gateway.reads()).isEmpty();
  }

  @Test
  void aDocumentVanepLostTrackOfIsNotCancelledAfterBothSigned() throws Exception {
    String lost = sendContractLosingTheAnswer();
    gateway.failWith(SignatureProviderException.ofTransient("Down", null));
    expectProblem(changeTo("CANCELLED"), 503, "contract.signature.provider_unavailable");
    gateway.recover();
    signBothOnlyAtTheProvider(lost, signedAt);

    expectProblem(changeTo("CANCELLED"), 409, "contract.signature.already_signed");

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

    changeTo("CANCELLED").andExpect(status().isOk());

    runDueJobs();
    assertThat(gateway.isCancelled(lost)).isTrue();
  }

  @Test
  void withoutAnAnswerFromTheProviderNothingChanges() throws Exception {
    sendContract();
    gateway.failWith(SignatureProviderException.ofPermanent("Wrong key", null));

    expectProblem(changeTo("CANCELLED"), 503, "contract.signature.provider_unavailable");

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.AWAITING_SIGNATURES);
    assertThat(findDocument().getCancelReason()).isNull();
  }

  @Test
  void aContractWhoseProviderDocumentIsGoneCanBeCancelled() throws Exception {
    sendContract();
    gateway.delete(findProviderId(contractToken));

    cancel();
    runDueJobs();
    assertThat(jdbc.queryForObject("select count(*) from failed_jobs", Long.class)).isZero();
  }

  @Test
  void theAdminActivatesOnlyFromTheStartDateAndNeverPublishesAutomaticStartEvent()
      throws Exception {
    moveContractTo(ContractStatus.SIGNED);
    LocalDate today = LocalDate.now(TripService.SERVICE_ZONE);
    jdbc.update(
        "update contract set starts_on = ? where token = ?", today.plusDays(1), contractToken);

    expectProblem(changeTo("ACTIVE"), 422, "contract.activation.before_start");
    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.SIGNED);

    jdbc.update("update contract set starts_on = ? where token = ?", today, contractToken);
    changeTo("ACTIVE").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACTIVE"));
    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.ACTIVE);
    assertThat(applicationEvents.stream(ContractTermEvent.Started.class).toList()).isEmpty();
  }

  private int findDeletionStatus() {
    try {
      return delete(contractToken).andReturn().getResponse().getStatus();
    } catch (Exception unexpected) {
      throw new IllegalStateException(unexpected);
    }
  }

  private ResultActions delete(String token) throws Exception {
    return mockMvc.perform(
        MockMvcRequestBuilders.delete("/api/contracts/" + token)
            .with(jwt().authorities(new SimpleGrantedAuthority("delete_contract"))));
  }

  private void cancel() throws Exception {
    changeTo("CANCELLED")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"))
        .andExpect(jsonPath("$.signature.cancelReason").value("ADMIN_CANCELLED"));
  }

  private void expectProblem(ResultActions result, int status, String code) throws Exception {
    result.andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
  }

  private ResultActions changeTo(String status) throws Exception {
    return mockMvc.perform(patchStatus(contractToken, status));
  }

  private MockHttpServletRequestBuilder patchStatus(String token, String status) {
    return patch("/api/contracts/" + token)
        .with(
            jwt()
                .jwt(claims -> claims.subject("admin@vanep.com"))
                .authorities(new SimpleGrantedAuthority("update_contract")))
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"status\": \"" + status + "\"}");
  }
}
