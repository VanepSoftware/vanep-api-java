package br.com.vanep.contractsignature;

import static br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.contractsignature.service.SignatureSweepService;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.signature.gateway.SignatureEnvelope;
import br.com.vanep.signature.gateway.SignatureRequest;
import br.com.vanep.signature.gateway.Signer;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@RecordApplicationEvents
@TestPropertySource(properties = "vanep.signature.enabled=false")
class SigningDisabledTest extends SignatureFlowTestBase {

  @Autowired private WebApplicationContext context;
  @Autowired private SignatureSweepService sweep;
  @Autowired private ApplicationEvents applicationEvents;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    printDocument();
  }

  @Test
  void aContractNeverSentHasNoLinkAndNoRefusal() throws Exception {
    refuse()
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("contract.signature.disabled"));
    findLink()
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("contract.signature.disabled"));
  }

  // Turning signing off stops new sendings only: what was sent goes on to the end.
  @Test
  void aContractSentBeforeKeepsItsLinkAndCanBeRefused() throws Exception {
    sendForRealBefore();

    findLink().andExpect(status().isOk());
    refuse().andExpect(status().isOk());

    assertThat(findDocument().getCancelReason()).isEqualTo(ContractCancelReason.CLIENT_REFUSED);
  }

  @Test
  void aContractSentBeforeStillExpires() {
    sendForRealBefore();

    assertThat(sweep.sweepAwaiting(Instant.now().plus(Duration.ofDays(30)), 5)).isEqualTo(1);
    runDueJobs();

    assertThat(findDocument().getCancelReason()).isEqualTo(ContractCancelReason.SIGNATURE_EXPIRED);
  }

  @Test
  void theAdminDoesNotSignAContractSentBefore() throws Exception {
    sendForRealBefore();

    expectSigningRefused();
  }

  // The provider may already have the document, so it is never signed by hand.
  @Test
  void aContractWhoseSendingNeverFinishedIsOnlyCancelled() throws Exception {
    transaction.executeWithoutResult(
        status ->
            documents.markSendRequested(
                findDocument().getId(), "send-job", Instant.parse("2027-01-11T12:00:00Z")));

    findLink()
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("contract.signature.disabled"));
    refuse()
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("contract.signature.disabled"));
    expectSigningRefused();

    changeTo("CANCELLED");
    assertThat(findDocument().getCancelReason()).isEqualTo(ContractCancelReason.ADMIN_CANCELLED);
  }

  @Test
  void theAdminStillSignsAndCancelsWithoutTellingTheParties() throws Exception {
    changeTo("SIGNED");
    changeTo("CANCELLED");

    assertThat(findDocument().getCancelReason()).isNull();
    assertThat(applicationEvents.stream(ContractSignatureEvent.class)).isEmpty();
    assertThat(findJobs(JobType.CANCEL_SIGNATURE_DOCUMENT)).isEmpty();
    assertThat(gateway.reads()).isEmpty();
  }

  @Test
  void aContractSentBeforeIsStillCancelledAtTheProvider() throws Exception {
    markSentBefore();

    changeTo("CANCELLED");

    assertThat(findDocument().getCancelReason()).isEqualTo(ContractCancelReason.ADMIN_CANCELLED);
    assertThat(findJobs(JobType.CANCEL_SIGNATURE_DOCUMENT)).hasSize(1);
  }

  @Test
  void aContractSentBeforeIsDeletedOnlyAfterItIsCancelled() throws Exception {
    markSentBefore();
    delete()
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("contract.signature.cancel_first"));

    changeTo("CANCELLED");
    delete().andExpect(status().isNoContent());
  }

  @Test
  void nothingSentMeansNoCallToTheProvider() {
    assertThat(sweep.sweepAwaiting(Instant.now().plus(Duration.ofDays(30)), 5)).isZero();
    assertThat(gateway.reads()).isEmpty();
  }

  private ResultActions refuse() throws Exception {
    return mockMvc.perform(
        post("/api/contracts/" + contractToken + "/refuse")
            .with(as(ana.getUser()))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"reason\": \"NO_LONGER_NEEDED\"}"));
  }

  private ResultActions findLink() throws Exception {
    return mockMvc.perform(
        get("/api/contracts/" + contractToken + "/signature-link").with(as(ana.getUser())));
  }

  // Sent while signing was on: the provider has the document and Vanep its links.
  private void sendForRealBefore() {
    SignatureEnvelope envelope =
        gateway.create(
            new SignatureRequest(
                contractToken,
                "Contrato " + contractToken,
                "Assine",
                new byte[] {1},
                List.of(
                    new Signer(ana.getUser().getEmail(), "Ana Souza", "11144477735"),
                    new Signer(carlos.getUser().getEmail(), "Carlos Lima", "52998224725")),
                Instant.now().plus(Duration.ofDays(4))));
    String client = envelope.signersInOrder().getFirst().signatureId();
    String driver = envelope.signersInOrder().getLast().signatureId();
    transaction.executeWithoutResult(
        status ->
            documents.markSent(
                findDocument().getId(),
                envelope.provider(),
                envelope.providerDocumentId(),
                envelope.sandbox(),
                client,
                driver,
                "https://sign.example.com/" + client,
                "https://sign.example.com/" + driver,
                Instant.now()));
  }

  private ResultActions delete() throws Exception {
    return mockMvc.perform(
        MockMvcRequestBuilders.delete("/api/contracts/" + contractToken)
            .with(jwt().authorities(new SimpleGrantedAuthority("delete_contract"))));
  }

  private void expectSigningRefused() throws Exception {
    mockMvc
        .perform(
            patch("/api/contracts/" + contractToken)
                .with(jwt().authorities(new SimpleGrantedAuthority("update_contract")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\": \"SIGNED\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("contract.signature.required"));
  }

  private void changeTo(String status) throws Exception {
    mockMvc
        .perform(
            patch("/api/contracts/" + contractToken)
                .with(jwt().authorities(new SimpleGrantedAuthority("update_contract")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\": \"" + status + "\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value(status));
  }

  private void markSentBefore() {
    jdbc.update(
        "update contract_document set signature_provider = 'AUTENTIQUE',"
            + " signature_provider_document_id = 'sent-before', signature_sandbox = true,"
            + " signature_client_signature_id = 'c', signature_driver_signature_id = 'd',"
            + " signature_client_url = 'c', signature_driver_url = 'd',"
            + " signature_sent_at = current_timestamp");
  }
}
