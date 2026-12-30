package br.com.vanep.contractsignature;

import static br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import br.com.vanep.contractsignature.service.SignatureSweepService;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.signature.exception.SignatureProviderException;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

class SigningTurnedOffTest extends SignatureFlowTestBase {

  @Autowired private WebApplicationContext context;
  @Autowired private SignatureSweepService sweep;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  void aSentContractKeepsItsLinkAndCanBeRefused() throws Exception {
    sendThenTurnOff();

    findLink().andExpect(status().isOk());
    refuse().andExpect(status().isOk());

    assertThat(findDocument().getCancelReason()).isEqualTo(ContractCancelReason.CLIENT_REFUSED);
  }

  @Test
  void aSentContractStillExpires() {
    sendThenTurnOff();

    assertThat(sweep.sweepAwaiting(Instant.now().plus(Duration.ofDays(30)), 5)).isEqualTo(1);
    runDueJobs();

    assertThat(findDocument().getCancelReason()).isEqualTo(ContractCancelReason.SIGNATURE_EXPIRED);
  }

  @Test
  void theAdminOnlyCancelsASentContract() throws Exception {
    sendThenTurnOff();

    expectConflict(changeTo("SIGNED"), "contract.signature.required");
    changeTo("CANCELLED").andExpect(status().isOk());

    assertThat(findDocument().getCancelReason()).isEqualTo(ContractCancelReason.ADMIN_CANCELLED);
    assertThat(findJobs(JobType.CANCEL_SIGNATURE_DOCUMENT)).hasSize(1);
  }

  @Test
  void aSentContractIsDeletedOnlyAfterItIsCancelled() throws Exception {
    sendThenTurnOff();
    expectConflict(deleteContract(), "contract.signature.cancel_first");

    changeTo("CANCELLED").andExpect(status().isOk());
    deleteContract().andExpect(status().isNoContent());
  }

  @Test
  void aSendingThatFailedCanStillBeRetried() throws Exception {
    failSendingThenTurnOff();

    expectConflict(findLink(), "contract.signature.send_failed");
    expectConflict(changeTo("SIGNED"), "contract.signature.required");

    gateway.recover();
    retry().andExpect(status().isAccepted());
    expectConflict(findLink(), "contract.signature.not_sent");
    runDueJobs();

    findLink().andExpect(status().isOk());
  }

  @Test
  void theAdminCancelsAContractWhoseSendingFailed() throws Exception {
    failSendingThenTurnOff();
    gateway.recover();

    changeTo("CANCELLED").andExpect(status().isOk());

    assertThat(findStatus(contractToken)).isEqualTo(ContractStatus.CANCELLED);
    assertThat(findDocument().getCancelReason()).isEqualTo(ContractCancelReason.ADMIN_CANCELLED);
  }

  private void sendThenTurnOff() {
    sendContract();
    setSigningFlag(false, null, null);
    assertThat(findDocument().isSent()).isTrue();
  }

  private void failSendingThenTurnOff() {
    gateway.failWith(SignatureProviderException.ofPermanent("Refused", null));
    sendContract();
    setSigningFlag(false, null, null);
    assertThat(findDocument().getSignatureSendFailedAt()).isNotNull();
  }

  private ResultActions findLink() throws Exception {
    return mockMvc.perform(get(path("/signature-link")).with(as(ana.getUser())));
  }

  private ResultActions refuse() throws Exception {
    return mockMvc.perform(
        post(path("/refuse"))
            .with(as(ana.getUser()))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"reason\": \"NO_LONGER_NEEDED\"}"));
  }

  private ResultActions retry() throws Exception {
    return mockMvc.perform(post(path("/signature/retry")).with(admin("update_contract")));
  }

  private ResultActions changeTo(String status) throws Exception {
    return mockMvc.perform(
        patch(path(""))
            .with(admin("update_contract"))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"status\": \"" + status + "\"}"));
  }

  private ResultActions deleteContract() throws Exception {
    return mockMvc.perform(delete(path("")).with(admin("delete_contract")));
  }

  private void expectConflict(ResultActions result, String code) throws Exception {
    result.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(code));
  }

  private String path(String suffix) {
    return "/api/contracts/" + contractToken + suffix;
  }

  private RequestPostProcessor admin(String authority) {
    return jwt().authorities(new SimpleGrantedAuthority(authority));
  }
}
