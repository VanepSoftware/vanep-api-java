package br.com.vanep.user.access;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import br.com.vanep.shared.access.AccessMatrixSupport;
import java.util.List;

class UserAccessMatrixTest extends AccessMatrixSupport {

  @Override
  protected void createRecords() {}

  @Override
  protected List<Route> routes() {
    return List.of(
        route(
            "POST /users/search",
            200,
            () -> json(post("/api/users/search"), "{\"page\": 0, \"size\": 20}"),
            Caller.ADMIN),
        route(
            "GET /users/{token}",
            200,
            () -> get("/api/users/{token}", client.getUser().getToken()),
            Caller.ADMIN));
  }
}
