package br.com.vanep.dependent.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.shared.access.AccessMatrixSupport;
import br.com.vanep.shared.access.CallerJwt;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;

class DependentAccessMatrixTest extends AccessMatrixSupport {

  @Autowired private DependentRepository dependents;

  private String dependent;
  private String otherDependent;
  private String removedDependent;

  @Override
  protected void createRecords() {
    dependent = createDependent(client).getToken();
    otherDependent = createDependent(otherClient).getToken();
    DependentModel removed = createDependent(client);
    removedDependent = removed.getToken();
    dependents.delete(removed);
  }

  @Override
  protected List<Route> routes() {
    return List.of(
        route(
            "POST /dependent",
            201,
            () ->
                json(
                    post("/api/dependent"),
                    "{\"name\": \"Ana\", \"clientToken\": \"" + client.getToken() + "\"}"),
            Caller.ADMIN,
            Caller.CLIENT,
            Caller.OTHER_CLIENT),
        route(
            "GET /dependent",
            200,
            () -> get("/api/dependent"),
            Caller.ADMIN,
            Caller.CLIENT,
            Caller.OTHER_CLIENT),
        route(
            "GET /dependent/{token}",
            200,
            () -> get("/api/dependent/{token}", dependent),
            Caller.ADMIN,
            Caller.CLIENT),
        route(
            "PATCH /dependent/{token}",
            200,
            () -> json(patch("/api/dependent/{token}", dependent), "{}"),
            Caller.ADMIN,
            Caller.CLIENT),
        route(
            "DELETE /dependent/{token}",
            204,
            () -> delete("/api/dependent/{token}", dependent),
            Caller.ADMIN,
            Caller.CLIENT),
        route(
            "GET /dependent/{token}/school-days",
            200,
            () -> get("/api/dependent/{token}/school-days", dependent),
            Caller.ADMIN,
            Caller.CLIENT),
        route(
            "PUT /dependent/{token}/school-days",
            200,
            () -> json(put("/api/dependent/{token}/school-days", dependent), "{\"days\": []}"),
            Caller.ADMIN,
            Caller.CLIENT),
        route(
            "POST /dependent/{token}/restore",
            200,
            () -> post("/api/dependent/{token}/restore", removedDependent),
            Caller.ADMIN,
            Caller.CLIENT));
  }

  @Test
  void eachClientListsOnlyTheirOwnDependents() throws Exception {
    expectOnly(client, dependent);
    expectOnly(otherClient, otherDependent);
  }

  @Test
  void aClientNeverCreatesADependentInTheNameOfAnother() throws Exception {
    mockMvc
        .perform(
            json(
                    post("/api/dependent"),
                    "{\"name\": \"Ana\", \"clientToken\": \"" + otherClient.getToken() + "\"}")
                .with(CallerJwt.of(client.getUser())))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.client.token").value(client.getToken()));

    assertThat(dependents.findByClientId(otherClient.getId())).hasSize(1);
  }

  @Test
  void aClientWithoutAProfileNeverReachesTheDependentOfAnother() throws Exception {
    clients.delete(otherClient);

    for (AbstractMockHttpServletRequestBuilder<?> request :
        List.of(
            get("/api/dependent/{token}", dependent),
            json(patch("/api/dependent/{token}", dependent), "{\"name\": \"Changed\"}"),
            delete("/api/dependent/{token}", dependent),
            get("/api/dependent/{token}/school-days", dependent),
            json(put("/api/dependent/{token}/school-days", dependent), "{\"days\": []}"),
            post("/api/dependent/{token}/restore", removedDependent))) {
      mockMvc
          .perform(request.with(CallerJwt.of(otherClient.getUser())))
          .andExpect(status().isForbidden())
          .andExpect(jsonPath("$.code").value("client.profile.not_found"));
    }

    assertThat(dependents.findByToken(dependent).orElseThrow().getName()).isEqualTo("Dependent");
    assertThat(dependents.findByToken(removedDependent)).isEmpty();
  }

  @Test
  void aMissingDependentIsAnsweredByTheService() throws Exception {
    mockMvc
        .perform(get("/api/dependent/{token}", "missing").with(CallerJwt.of(client.getUser())))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("dependent.not_found"));
  }

  private void expectOnly(ClientModel caller, String expected) throws Exception {
    mockMvc
        .perform(get("/api/dependent").with(CallerJwt.of(caller.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].token").value(expected));
  }

  private DependentModel createDependent(ClientModel owner) {
    DependentModel created = new DependentModel();
    created.setClientId(owner.getId());
    created.setName("Dependent");
    return dependents.save(created);
  }
}
