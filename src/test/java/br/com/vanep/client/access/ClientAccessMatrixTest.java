package br.com.vanep.client.access;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import br.com.vanep.shared.access.AccessMatrixSupport;
import java.util.List;

class ClientAccessMatrixTest extends AccessMatrixSupport {

  @Override
  protected void createRecords() {}

  @Override
  protected List<Route> routes() {
    return List.of(
        route("GET /clients", 200, () -> get("/api/clients"), Caller.ADMIN),
        route(
            "GET /clients/{token}",
            200,
            () -> get("/api/clients/{token}", client.getToken()),
            Caller.ADMIN,
            Caller.CLIENT),
        route(
            "POST /clients/{token}/photo",
            400,
            () -> upload("/api/clients/{token}/photo", client.getToken()),
            Caller.ADMIN,
            Caller.CLIENT),
        route(
            "GET /clients/{token}/photo",
            404,
            () -> get("/api/clients/{token}/photo", client.getToken()),
            Caller.ADMIN,
            Caller.CLIENT));
  }
}
