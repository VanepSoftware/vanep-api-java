package br.com.vanep.assistant.access;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.assistant.enums.AssistantStatus;
import br.com.vanep.assistant.model.AssistantInviteModel;
import br.com.vanep.assistant.repository.AssistantInviteRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.shared.access.AccessMatrixSupport;
import br.com.vanep.shared.access.CallerJwt;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class AssistantAccessMatrixTest extends AccessMatrixSupport {

  @Autowired private AssistantInviteRepository invites;

  private String invite;

  @Override
  protected void createRecords() {
    assistant.setDriver(driver);
    assistant.setStatus(AssistantStatus.ACTIVE);
    assistant = assistants.save(assistant);
    otherAssistant.setDriver(otherDriver);
    otherAssistant.setStatus(AssistantStatus.ACTIVE);
    otherAssistant = assistants.save(otherAssistant);

    AssistantInviteModel created = new AssistantInviteModel();
    created.setDriver(driver);
    created.setAssistant(createAssistant("invited", "10000000008"));
    created.setExpiresAt(Instant.now().plus(Duration.ofDays(1)));
    invite = invites.save(created).getToken();
  }

  @Override
  protected List<Route> routes() {
    return List.of(
        route(
            "POST /assistants/invites",
            404,
            () -> json(post("/api/assistants/invites"), "{\"email\": \"nobody@vanep.com\"}"),
            Caller.DRIVER,
            Caller.OTHER_DRIVER),
        route(
            "DELETE /assistants/invites/{token}",
            204,
            () -> delete("/api/assistants/invites/{token}", invite),
            Caller.DRIVER),
        route(
            "GET /assistants",
            200,
            () -> get("/api/assistants"),
            Caller.DRIVER,
            Caller.OTHER_DRIVER),
        route(
            "POST /assistants/{token}/pause",
            204,
            () -> post("/api/assistants/{token}/pause", assistant.getToken()),
            Caller.DRIVER),
        route(
            "POST /assistants/{token}/resume",
            409,
            () -> post("/api/assistants/{token}/resume", assistant.getToken()),
            Caller.DRIVER),
        route(
            "POST /assistants/{token}/revoke",
            204,
            () -> post("/api/assistants/{token}/revoke", assistant.getToken()),
            Caller.DRIVER),
        route(
            "POST /assistants/{token}/photo",
            400,
            () -> upload("/api/assistants/{token}/photo", assistant.getToken()),
            Caller.DRIVER,
            Caller.ASSISTANT),
        route(
            "GET /assistants/{token}/photo",
            404,
            () -> get("/api/assistants/{token}/photo", assistant.getToken()),
            Caller.DRIVER,
            Caller.ASSISTANT));
  }

  @Test
  void eachDriverListsOnlyTheirOwnAssistants() throws Exception {
    expectOnly(driver, "assistant", "invited@vanep.com");
    expectOnly(otherDriver, "other-assistant");
  }

  private void expectOnly(DriverModel caller, String... expectedNames) throws Exception {
    mockMvc
        .perform(get("/api/assistants").with(CallerJwt.of(caller.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[*].name").value(containsInAnyOrder(expectedNames)));
  }
}
