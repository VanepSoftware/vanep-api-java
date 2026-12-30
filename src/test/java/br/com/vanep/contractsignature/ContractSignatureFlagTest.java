package br.com.vanep.contractsignature;

import static br.com.vanep.servicerequest.controller.ServiceRequestControllerFixtures.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.client.model.ClientModel;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

class ContractSignatureFlagTest extends SignatureFlowTestBase {

  @Autowired private WebApplicationContext context;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  void theDriverInTheListDecidesForTheFamilyThatAccepts() throws Exception {
    setSigningFlag(true, null, List.of(carlos.getUser().getToken()));

    String token = acceptThroughTheApi(createBruno());
    sendContract();

    assertThat(isSignedDigitally(token)).isTrue();
    assertThat(findDocument(token).isSent()).isTrue();
  }

  @Test
  void aFamilyInTheListDoesNotTurnSigningOnForItsDriver() throws Exception {
    ClientModel bruno = createBruno();
    setSigningFlag(true, null, List.of(bruno.getUser().getToken()));

    String token = acceptThroughTheApi(bruno);
    sendContract();

    assertThat(isSignedDigitally(token)).isFalse();
    assertThat(findDocument(token).isSendingRequested()).isFalse();
  }

  @Test
  void theWorkerSendsAContractAcceptedUnderAPercentage() throws Exception {
    setSigningFlag(true, 100, null);

    String token = acceptThroughTheApi(createBruno());
    sendContract();

    assertThat(isSignedDigitally(token)).isTrue();
    assertThat(findDocument(token).isSent()).isTrue();
  }

  @Test
  void turningTheFlagOffKeepsTheContractsAlreadyAcceptedGoing() throws Exception {
    setSigningFlag(false, null, null);

    sendContract();

    assertThat(findDocument().isSent()).isTrue();
    mockMvc
        .perform(get("/api/contracts/" + contractToken + "/signature-link").with(as(ana.getUser())))
        .andExpect(status().isOk());
    assertThat(isSignedDigitally(acceptThroughTheApi(createBruno()))).isFalse();
  }

  @Test
  void turningTheFlagOnSendsAContractAcceptedBeforeOnlyWhenTheAdminAsks() throws Exception {
    String before = acceptWithTheFlagOff();
    setSigningFlag(true, null, List.of(carlos.getUser().getToken()));
    sendContract();
    assertThat(isSignedDigitally(before)).isFalse();
    assertThat(findDocument(before).isSendingRequested()).isFalse();

    retrySending(before).andExpect(status().isAccepted());
    setSigningFlag(false, null, null);
    runDueJobs();

    assertThat(isSignedDigitally(before)).isTrue();
    assertThat(findDocument(before).isSent()).isTrue();
  }

  @Test
  void aContractAcceptedBeforeWaitsUntilTheFlagIsOnForItsDriver() throws Exception {
    setSigningFlag(false, null, null);
    ClientModel bruno = createBruno();
    String before = acceptThroughTheApi(bruno);
    printDocument();
    expectConflict(retrySending(before), "contract.signature.disabled");

    setSigningFlag(true, null, List.of(bruno.getUser().getToken()));
    expectConflict(retrySending(before), "contract.signature.disabled");

    assertThat(isSignedDigitally(before)).isFalse();
    assertThat(findDocument(before).isSendingRequested()).isFalse();
  }

  @Test
  void aRetryThatIsRefusedLeavesTheContractAsItWas() throws Exception {
    String before = acceptWithTheFlagOff();
    setSigningFlag(true, null, null);

    expectConflict(retrySending(before), "contract.document.not_ready");

    assertThat(isSignedDigitally(before)).isFalse();
  }

  @Test
  void anUnknownProposalIsStillNotFound() throws Exception {
    mockMvc
        .perform(
            post("/api/clients/me/proposals/missing/accept")
                .with(as(ana.getUser()))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"childDataConsent\": true}"))
        .andExpect(status().isNotFound());
  }

  private String acceptWithTheFlagOff() throws Exception {
    setSigningFlag(false, null, null);
    return acceptThroughTheApi(createBruno());
  }

  private ResultActions retrySending(String token) throws Exception {
    return mockMvc.perform(
        post("/api/contracts/" + token + "/signature/retry")
            .with(jwt().authorities(new SimpleGrantedAuthority("update_contract"))));
  }

  private void expectConflict(ResultActions result, String code) throws Exception {
    result.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(code));
  }

  private ClientModel createBruno() {
    return createClient("Bruno Lima", "bruno@vanep.com", "39053344705");
  }

  private String acceptThroughTheApi(ClientModel client) throws Exception {
    String proposal = sendProposalTo(client);
    mockMvc
        .perform(
            post("/api/clients/me/proposals/" + proposal + "/accept")
                .with(as(client.getUser()))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"childDataConsent\": true}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.contractToken").isNotEmpty());
    return jdbc.queryForObject(
        "select contract.token from contract"
            + " join proposal on proposal.resulting_contract_id = contract.id"
            + " where proposal.token = ?",
        String.class,
        proposal);
  }

  private boolean isSignedDigitally(String token) {
    return contracts.findByToken(token).orElseThrow().isDigitalSignature();
  }
}
