package br.com.vanep.clientrating.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientrating.model.ClientRatingModel;
import br.com.vanep.clientrating.repository.ClientRatingRepository;
import br.com.vanep.shared.access.AccessMatrixSupport;
import br.com.vanep.shared.access.CallerJwt;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ClientRatingAccessMatrixTest extends AccessMatrixSupport {

  @Autowired private ClientRatingRepository ratings;

  private String rating;

  @Override
  protected void createRecords() {
    ClientRatingModel created = new ClientRatingModel();
    created.setLink(createLink(client, driver));
    created.setRating(BigDecimal.valueOf(4));
    rating = ratings.save(created).getToken();
    createLink(otherClient, driver);
    createLink(otherClient, otherDriver);
  }

  @Override
  protected List<Route> routes() {
    return List.of(
        route(
            "POST /client-ratings",
            422,
            () -> json(post("/api/client-ratings"), ratingOf(otherClient)),
            Caller.DRIVER,
            Caller.OTHER_DRIVER),
        route(
            "GET /client-ratings",
            200,
            () -> get("/api/client-ratings"),
            Caller.ADMIN,
            Caller.DRIVER,
            Caller.OTHER_DRIVER),
        route(
            "GET /client-ratings?clientToken",
            200,
            () -> get("/api/client-ratings").param("clientToken", client.getToken()),
            Caller.ADMIN,
            Caller.DRIVER,
            Caller.OTHER_DRIVER),
        route(
            "GET /client-ratings/{token}",
            200,
            () -> get("/api/client-ratings/{token}", rating),
            Caller.ADMIN,
            Caller.DRIVER,
            Caller.OTHER_DRIVER),
        route(
            "DELETE /client-ratings/{token}",
            204,
            () -> delete("/api/client-ratings/{token}", rating),
            Caller.ADMIN,
            Caller.DRIVER));
  }

  @Test
  void aDriverNeverRatesAClientOfAnotherDriver() throws Exception {
    mockMvc
        .perform(
            json(post("/api/client-ratings"), ratingOf(client))
                .with(CallerJwt.of(otherDriver.getUser())))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("client_rating.link.not_found"));

    assertThat(ratings.count()).isEqualTo(1);
  }

  private static String ratingOf(ClientModel rated) {
    return "{\"clientToken\": \"" + rated.getToken() + "\", \"rating\": 5}";
  }
}
