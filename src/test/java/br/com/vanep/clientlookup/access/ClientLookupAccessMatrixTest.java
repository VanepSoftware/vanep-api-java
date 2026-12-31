package br.com.vanep.clientlookup.access;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import br.com.vanep.shared.access.AccessMatrixSupport;
import java.util.List;

class ClientLookupAccessMatrixTest extends AccessMatrixSupport {

  @Override
  protected void createRecords() {}

  @Override
  protected List<Route> routes() {
    return List.of(
        route(
            "POST /clients/search",
            200,
            () -> json(post("/api/clients/search"), "{\"page\":0,\"size\":20}"),
            Caller.ADMIN),
        route(
            "GET /clients/{token}/details",
            200,
            () -> get("/api/clients/{token}/details", client.getToken()),
            Caller.ADMIN));
  }
}
