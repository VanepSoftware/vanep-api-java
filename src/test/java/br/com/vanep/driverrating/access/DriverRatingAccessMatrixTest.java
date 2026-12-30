package br.com.vanep.driverrating.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.driverrating.model.DriverRatingModel;
import br.com.vanep.driverrating.repository.DriverRatingRepository;
import br.com.vanep.shared.access.AccessMatrixSupport;
import br.com.vanep.shared.access.CallerJwt;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class DriverRatingAccessMatrixTest extends AccessMatrixSupport {

  @Autowired private DriverRatingRepository ratings;

  private String rating;

  @Override
  protected void createRecords() {
    DriverRatingModel created = new DriverRatingModel();
    created.setLink(createLink(client, driver));
    created.setRating(BigDecimal.valueOf(4));
    rating = ratings.save(created).getToken();
    createLink(client, otherDriver);
    createLink(otherClient, otherDriver);
  }

  @Override
  protected List<Route> routes() {
    return List.of(
        route(
            "POST /driver-ratings",
            422,
            () -> json(post("/api/driver-ratings"), ratingOf(otherDriver)),
            Caller.CLIENT,
            Caller.OTHER_CLIENT),
        route("GET /driver-ratings", 200, () -> get("/api/driver-ratings"), Caller.ADMIN),
        route(
            "GET /driver-ratings/status",
            200,
            () -> get("/api/driver-ratings/status").param("driverToken", driver.getToken()),
            Caller.CLIENT,
            Caller.OTHER_CLIENT),
        route(
            "GET /driver-ratings/{token}",
            200,
            () -> get("/api/driver-ratings/{token}", rating),
            Caller.ADMIN,
            Caller.CLIENT),
        route(
            "DELETE /driver-ratings/{token}",
            204,
            () -> delete("/api/driver-ratings/{token}", rating),
            Caller.ADMIN));
  }

  @Test
  void aClientNeverRatesADriverOfAnotherClient() throws Exception {
    mockMvc
        .perform(
            json(post("/api/driver-ratings"), ratingOf(driver))
                .with(CallerJwt.of(otherClient.getUser())))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("driver_rating.link.not_found"));

    assertThat(ratings.count()).isEqualTo(1);
  }

  private static String ratingOf(DriverModel rated) {
    return "{\"driverToken\": \"" + rated.getToken() + "\", \"rating\": 5}";
  }
}
