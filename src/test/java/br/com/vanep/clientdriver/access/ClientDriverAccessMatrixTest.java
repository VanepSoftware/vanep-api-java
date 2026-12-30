package br.com.vanep.clientdriver.access;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.shared.access.AccessMatrixSupport;
import java.util.List;

class ClientDriverAccessMatrixTest extends AccessMatrixSupport {

  private String link;
  private String removedLink;

  @Override
  protected void createRecords() {
    link = createLink(client, driver).getToken();
    ClientDriverModel removed = createLink(client, otherDriver);
    removedLink = removed.getToken();
    links.delete(removed);
    approve(otherDriver);
  }

  @Override
  protected List<Route> routes() {
    return List.of(
        route(
            "POST /client-drivers",
            201,
            () ->
                json(
                    post("/api/client-drivers"),
                    "{\"clientToken\": \""
                        + otherClient.getToken()
                        + "\", \"driverToken\": \""
                        + otherDriver.getToken()
                        + "\", \"origin\": \"CLIENT_SEARCH\"}"),
            Caller.ADMIN),
        route("GET /client-drivers", 200, () -> get("/api/client-drivers"), Caller.ADMIN),
        route(
            "GET /client-drivers/{token}",
            200,
            () -> get("/api/client-drivers/{token}", link),
            Caller.ADMIN,
            Caller.DRIVER,
            Caller.CLIENT),
        route(
            "DELETE /client-drivers/{token}",
            204,
            () -> delete("/api/client-drivers/{token}", link),
            Caller.ADMIN),
        route(
            "POST /client-drivers/{token}/restore",
            200,
            () -> post("/api/client-drivers/{token}/restore", removedLink),
            Caller.ADMIN),
        route(
            "POST /client-drivers/{token}/block",
            200,
            () -> post("/api/client-drivers/{token}/block", link),
            Caller.DRIVER,
            Caller.CLIENT),
        route(
            "POST /client-drivers/{token}/unblock",
            409,
            () -> post("/api/client-drivers/{token}/unblock", link),
            Caller.DRIVER,
            Caller.CLIENT));
  }
}
