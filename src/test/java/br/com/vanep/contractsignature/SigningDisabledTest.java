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
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@RecordApplicationEvents
class SigningDisabledTest extends SignatureFlowTestBase {

  @Autowired private WebApplicationContext context;
  @Autowired private SignatureSweepService sweep;
  @Autowired private ApplicationEvents applicationEvents;

  private MockMvc mockMvc;

  @Override
  protected boolean startsWithSigningOn() {
    return false;
  }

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

  @Test
  void theAdminOnlyCancelsAndWithoutTellingTheParties() throws Exception {
    changeTo("SIGNED")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("contract.signature.required"));
    changeTo("CANCELLED")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"));

    assertThat(findDocument().getCancelReason()).isNull();
    assertThat(applicationEvents.stream(ContractSignatureEvent.class)).isEmpty();
    assertThat(findJobs(JobType.CANCEL_SIGNATURE_DOCUMENT)).isEmpty();
    assertThat(gateway.reads()).isEmpty();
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

  private ResultActions changeTo(String status) throws Exception {
    return mockMvc.perform(
        patch("/api/contracts/" + contractToken)
            .with(jwt().authorities(new SimpleGrantedAuthority("update_contract")))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\": \"" + status + "\"}"));
  }
}
