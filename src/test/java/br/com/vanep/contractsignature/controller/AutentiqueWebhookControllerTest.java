package br.com.vanep.contractsignature.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.contractsignature.SignatureFlowTestBase;
import br.com.vanep.job.enums.JobType;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.concurrent.CompletableFuture;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@ExtendWith(OutputCaptureExtension.class)
class AutentiqueWebhookControllerTest extends SignatureFlowTestBase {

  @Autowired private WebApplicationContext context;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  void anEventSignedWithAnyOfTheSecretsIsRecordedAndReconciled() throws Exception {
    deliver(read("webhook-signature-accepted"), "first-secret").andExpect(status().isOk());
    deliver(read("webhook-document-finished"), "second-secret").andExpect(status().isOk());

    assertThat(
            jdbc.queryForList(
                "select provider_document_id || ' ' || event_type from signature_webhook_event"
                    + " order by id",
                String.class))
        .containsExactly("fake-document-1 signature.accepted", "fake-document-1 document.finished");
    assertThat(findJobs(JobType.RECONCILE_CONTRACT_SIGNATURE))
        .hasSize(2)
        .allSatisfy(
            job ->
                assertThat(job.getPayload())
                    .containsEntry("providerDocumentId", "fake-document-1")
                    .containsEntry("deliveryFailedAt", null));
  }

  @Test
  void aForgedEventChangesNothing() throws Exception {
    byte[] body = read("webhook-signature-accepted");

    deliver(body, "another-secret")
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("webhook.signature.invalid"));
    mockMvc.perform(webhook(body)).andExpect(status().isUnauthorized());
    mockMvc.perform(post("/api/webhooks/autentique")).andExpect(status().isUnauthorized());

    assertNothingRecorded();
  }

  @Test
  void aRejectedEventIsRecordedAndReconciled() throws Exception {
    byte[] rejected =
        replace("webhook-signature-accepted", "signature.accepted", "signature.rejected");

    deliver(rejected, "first-secret").andExpect(status().isOk());

    assertThat(
            jdbc.queryForList(
                "select provider_document_id || ' ' || event_type from signature_webhook_event",
                String.class))
        .containsExactly("fake-document-1 signature.rejected");
    assertThat(findJobs(JobType.RECONCILE_CONTRACT_SIGNATURE)).hasSize(1);
  }

  @Test
  void theSameEventTwiceIsRecordedAndReconciledOnce() throws Exception {
    byte[] body = read("webhook-signature-accepted");

    deliver(body, "first-secret").andExpect(status().isOk());
    deliver(body, "first-secret").andExpect(status().isOk());

    assertThat(countEvents()).isEqualTo(1);
    assertThat(findJobs(JobType.RECONCILE_CONTRACT_SIGNATURE)).hasSize(1);
  }

  @Test
  void aStaleAppTokenDoesNotMatter() throws Exception {
    byte[] body = read("webhook-signature-accepted");

    mockMvc
        .perform(
            webhook(body)
                .header("x-autentique-signature", sign(body, "first-secret"))
                .header("Authorization", "Bearer expired"))
        .andExpect(status().isOk());

    assertThat(countEvents()).isEqualTo(1);
    mockMvc.perform(get("/api/webhooks/autentique")).andExpect(status().isUnauthorized());
  }

  @Test
  void ignoredEventsAreAnsweredWithoutBeingRecorded() throws Exception {
    byte[] otherType =
        replace("webhook-signature-accepted", "signature.accepted", "signature.viewed");
    byte[] production =
        replace("webhook-document-finished", "\"sandbox\": true", "\"sandbox\": false");

    deliver(otherType, "first-secret").andExpect(status().isOk());
    deliver(production, "first-secret").andExpect(status().isOk());

    assertNothingRecorded();
  }

  @Test
  void aFailedEmailDeliveryIsRecordedOnTheDocumentByTheJob(CapturedOutput output) throws Exception {
    sendContract();
    byte[] body =
        replace("webhook-signature-accepted", "signature.accepted", "signature.delivery_failed");

    deliverWhileTheDocumentIsLocked(body);

    assertThat(output).contains("contract_signature_delivery_failed document=fake-document-1");
    assertThat(findDocument().getSignatureDeliveryFailedAt()).isNull();
    Instant receivedAt =
        jdbc.queryForObject("select received_at from signature_webhook_event", OffsetDateTime.class)
            .toInstant();
    runDueJobs();
    assertThat(findDocument().getSignatureDeliveryFailedAt()).isEqualTo(receivedAt);
  }

  // The body carries the CPF, IP and place of whoever signs (LGPD).
  @Test
  void nothingPersonalReachesTheDatabaseOrTheLogs(CapturedOutput output) throws Exception {
    deliver(read("webhook-signature-accepted"), "first-secret").andExpect(status().isOk());
    deliver(read("webhook-signature-accepted"), "another-secret");
    String stored =
        jdbc.queryForList("select * from signature_webhook_event").toString()
            + jdbc.queryForList("select payload from jobs").toString();

    for (String personal : new String[] {"11144477735", "203.0.113.7", "Curitiba", "1990-01-01"}) {
      assertThat(stored).doesNotContain(personal);
      assertThat(output.getAll()).doesNotContain(personal);
    }
  }

  // As a reconciliation in progress does while it waits for the provider.
  private void deliverWhileTheDocumentIsLocked(byte[] body) {
    transaction.executeWithoutResult(
        status -> {
          documents.lockByContractToken(contractToken).orElseThrow();
          CompletableFuture.runAsync(() -> deliverAccepted(body)).join();
        });
  }

  private void deliverAccepted(byte[] body) {
    try {
      deliver(body, "first-secret").andExpect(status().isOk());
    } catch (Exception unexpected) {
      throw new IllegalStateException(unexpected);
    }
  }

  private void assertNothingRecorded() {
    assertThat(countEvents()).isZero();
    assertThat(findJobs(JobType.RECONCILE_CONTRACT_SIGNATURE)).isEmpty();
  }

  private long countEvents() {
    return jdbc.queryForObject("select count(*) from signature_webhook_event", Long.class);
  }

  private ResultActions deliver(byte[] body, String secret) throws Exception {
    return mockMvc.perform(webhook(body).header("x-autentique-signature", sign(body, secret)));
  }

  private MockHttpServletRequestBuilder webhook(byte[] body) {
    return post("/api/webhooks/autentique").contentType(MediaType.APPLICATION_JSON).content(body);
  }

  private String sign(byte[] body, String secret) throws Exception {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    return HexFormat.of().formatHex(mac.doFinal(body));
  }

  private byte[] replace(String fixture, String target, String replacement) throws IOException {
    return new String(read(fixture), StandardCharsets.UTF_8)
        .replace(target, replacement)
        .getBytes(StandardCharsets.UTF_8);
  }

  private byte[] read(String fixture) throws IOException {
    return new ClassPathResource("fixtures/autentique/" + fixture + ".json")
        .getContentAsByteArray();
  }
}
