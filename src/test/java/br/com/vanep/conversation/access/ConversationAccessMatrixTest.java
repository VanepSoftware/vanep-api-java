package br.com.vanep.conversation.access;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.conversation.model.ConversationModel;
import br.com.vanep.conversation.repository.ConversationRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.shared.access.AccessMatrixSupport;
import br.com.vanep.shared.access.CallerJwt;
import br.com.vanep.user.model.UserModel;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ConversationAccessMatrixTest extends AccessMatrixSupport {

  @Autowired private ConversationRepository conversations;

  private String conversation;
  private String otherConversation;

  @Override
  protected void createRecords() {
    createLink(client, driver);
    conversation = createConversation(client, driver).getToken();
    otherConversation = createConversation(otherClient, otherDriver).getToken();
  }

  @Override
  protected List<Route> routes() {
    return List.of(
        route(
            "GET /conversations/me",
            200,
            () -> get("/api/conversations/me"),
            Caller.ADMIN,
            Caller.DRIVER,
            Caller.OTHER_DRIVER,
            Caller.CLIENT,
            Caller.OTHER_CLIENT),
        route(
            "GET /conversations/{token}/messages",
            200,
            () -> get("/api/conversations/{token}/messages", conversation),
            Caller.DRIVER,
            Caller.CLIENT),
        route(
            "GET /conversations/{token}/messages?after",
            404,
            () ->
                get("/api/conversations/{token}/messages", conversation).param("after", "missing"),
            Caller.DRIVER,
            Caller.CLIENT),
        route(
            "POST /conversations/{token}/messages",
            201,
            () ->
                json(
                    post("/api/conversations/{token}/messages", conversation),
                    "{\"body\": \"Hello\"}"),
            Caller.DRIVER,
            Caller.CLIENT));
  }

  @Test
  void eachPersonListsOnlyTheirOwnConversations() throws Exception {
    expectOnly(client.getUser(), conversation);
    expectOnly(driver.getUser(), conversation);
    expectOnly(otherClient.getUser(), otherConversation);
    expectOnly(otherDriver.getUser(), otherConversation);
  }

  @Test
  void anAdminHasNoConversations() throws Exception {
    mockMvc
        .perform(get("/api/conversations/me").with(CallerJwt.of(admin)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(0));
  }

  private void expectOnly(UserModel caller, String expected) throws Exception {
    mockMvc
        .perform(get("/api/conversations/me").with(CallerJwt.of(caller)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].token").value(expected));
  }

  private ConversationModel createConversation(ClientModel withClient, DriverModel withDriver) {
    ConversationModel created = new ConversationModel();
    created.setClient(withClient);
    created.setDriver(withDriver);
    return conversations.save(created);
  }
}
