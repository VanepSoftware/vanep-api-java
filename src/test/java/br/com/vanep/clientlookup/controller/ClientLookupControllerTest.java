package br.com.vanep.clientlookup.controller;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientlookup.ClientLookupTestSupport;
import br.com.vanep.shared.access.CallerJwt;
import br.com.vanep.user.enums.UserType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

class ClientLookupControllerTest extends ClientLookupTestSupport {

  @Autowired private WebApplicationContext context;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  void searchAnswersThePageWithoutCpfNorPhone() throws Exception {
    ClientModel helena = saveClient("Helena Costa", user -> user.setPhone("61998123456"));
    saveClient("Bianca");

    search(
            """
            {"page":0,"size":20,"q":"helena","contractStates":["NONE"],
             "createdFrom":"2020-01-01T03:00:00Z"}
            """)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(1)))
        .andExpect(jsonPath("$.content[0].token").value(helena.getToken()))
        .andExpect(jsonPath("$.content[0].contractState").value("NONE"))
        .andExpect(jsonPath("$.content[0].phone").doesNotExist())
        .andExpect(jsonPath("$.content[0].document").doesNotExist())
        .andExpect(jsonPath("$.page.totalElements").value(1))
        .andExpect(jsonPath("$.page.size").value(20));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{}",
        "{\"page\":-1,\"size\":20}",
        "{\"page\":2147483647,\"size\":100}",
        "{\"page\":0,\"size\":0}",
        "{\"page\":0,\"size\":101}",
        "{\"page\":0,\"size\":20,\"contractStates\":[\"OTHER\"]}"
      })
  void searchRejectsAnInvalidBody(String body) throws Exception {
    search(body).andExpect(status().isBadRequest());
  }

  @Test
  void searchRejectsALongText() throws Exception {
    search("{\"page\":0,\"size\":20,\"q\":\"" + "a".repeat(101) + "\"}")
        .andExpect(status().isBadRequest());
  }

  @Test
  void detailsAnswerTheClientWithoutTheRating() throws Exception {
    ClientModel helena = saveClient("Helena Costa");

    details(helena.getToken())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.token").value(helena.getToken()))
        .andExpect(jsonPath("$.missing[0].field").value("PHONE"))
        .andExpect(jsonPath("$.rating").doesNotExist());
  }

  @Test
  void detailsOfAnUnknownClientIsNotFound() throws Exception {
    details("missing")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("client.profile.not_found"));
  }

  private ResultActions details(String token) throws Exception {
    return mockMvc.perform(
        get("/api/clients/{token}/details", token)
            .with(CallerJwt.of(UserType.ADMIN, "caller-uid")));
  }

  private ResultActions search(String body) throws Exception {
    return mockMvc.perform(
        post("/api/clients/search")
            .with(CallerJwt.of(UserType.ADMIN, "caller-uid"))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }
}
