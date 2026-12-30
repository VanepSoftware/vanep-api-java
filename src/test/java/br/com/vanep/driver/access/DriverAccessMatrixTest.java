package br.com.vanep.driver.access;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.shared.access.AccessMatrixSupport;
import java.util.List;

class DriverAccessMatrixTest extends AccessMatrixSupport {

  @Override
  protected void createRecords() {
    otherDriver.setApprovalStatus(DriverApprovalStatus.APPROVED);
    otherDriver = drivers.save(otherDriver);
  }

  @Override
  protected List<Route> routes() {
    return List.of(
        route("GET /drivers", 200, () -> get("/api/drivers"), Caller.ADMIN),
        route(
            "GET /drivers/{token}",
            200,
            () -> get("/api/drivers/{token}", driver.getToken()),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "PUT /drivers/{token}",
            200,
            () ->
                json(
                    put("/api/drivers/{token}", driver.getToken()),
                    "{\"displayName\": \"Van do Carlos\", \"available\": false}"),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "DELETE /drivers/{token}",
            204,
            () -> delete("/api/drivers/{token}", driver.getToken()),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "POST /drivers/{token}/restore",
            409,
            () -> post("/api/drivers/{token}/restore", driver.getToken()),
            Caller.ADMIN),
        route(
            "POST /drivers/{token}/photo",
            400,
            () -> upload("/api/drivers/{token}/photo", driver.getToken()),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "GET /drivers/{token}/photo",
            404,
            () -> get("/api/drivers/{token}/photo", driver.getToken()),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "GET /drivers/{token}/photo of a driver in the search",
            404,
            () -> get("/api/drivers/{token}/photo", otherDriver.getToken()),
            Caller.ADMIN,
            Caller.DRIVER,
            Caller.OTHER_DRIVER,
            Caller.CLIENT,
            Caller.OTHER_CLIENT,
            Caller.ASSISTANT,
            Caller.OTHER_ASSISTANT),
        route("GET /drivers/pending", 200, () -> get("/api/drivers/pending"), Caller.ADMIN),
        route(
            "POST /drivers/{token}/approve",
            400,
            () -> post("/api/drivers/{token}/approve", driver.getToken()),
            Caller.ADMIN),
        route(
            "POST /drivers/{token}/reject",
            400,
            () ->
                json(
                    post("/api/drivers/{token}/reject", driver.getToken()),
                    "{\"reasonCode\": \"OTHER\", \"reason\": \"Dados divergentes\"}"),
            Caller.ADMIN),
        route("GET /drivers/compliance", 200, () -> get("/api/drivers/compliance"), Caller.ADMIN),
        route(
            "GET /drivers/compliance/counts",
            200,
            () -> get("/api/drivers/compliance/counts"),
            Caller.ADMIN),
        route(
            "GET /drivers/{token}/compliance",
            200,
            () -> get("/api/drivers/{token}/compliance", driver.getToken()),
            Caller.ADMIN));
  }
}
