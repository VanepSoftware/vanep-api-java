package br.com.vanep.contractsignature;

import static br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractsignature.event.ContractSignatureEvent;
import br.com.vanep.contractsignature.service.SignatureSweepService;
import br.com.vanep.job.enums.JobType;
import java.time.Duration;
import java.time.Instant;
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
  void nobodyRefusesInTheApp() throws Exception {
    mockMvc
        .perform(
            post("/api/contracts/" + contractToken + "/refuse")
                .with(as(ana.getUser()))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\": \"NO_LONGER_NEEDED\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("contract.signature.disabled"));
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
  void theDeadlinesDoNotRun() {
    markSentBefore();

    assertThat(sweep.sweepAwaiting(Instant.now().plus(Duration.ofDays(30)), 5)).isZero();
    assertThat(gateway.reads()).isEmpty();
  }

  private ResultActions delete() throws Exception {
    return mockMvc.perform(
        MockMvcRequestBuilders.delete("/api/contracts/" + contractToken)
            .with(jwt().authorities(new SimpleGrantedAuthority("delete_contract"))));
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
