package br.com.vanep.trip.access;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import br.com.vanep.shared.access.AccessMatrixSupport;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.trip.model.TripModel;
import br.com.vanep.trip.repository.TripRepository;
import java.time.LocalDate;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;

class TripAccessMatrixTest extends AccessMatrixSupport {

  @Autowired private TripRepository trips;

  private String trip;
  private String removedTrip;

  @Override
  protected void createRecords() {
    trip = createTrip(OperationShift.MORNING).getToken();
    TripModel removed = createTrip(OperationShift.AFTERNOON);
    removedTrip = removed.getToken();
    trips.delete(removed);
    approve(driver);
    approve(otherDriver);
  }

  @Override
  protected List<Route> routes() {
    return List.of(
        route(
            "POST /trips",
            201,
            () ->
                json(
                    post("/api/trips"),
                    "{\"driverToken\": \""
                        + otherDriver.getToken()
                        + "\", \"serviceDate\": \"2026-03-02\", \"shift\": \"MORNING\"}"),
            Caller.ADMIN),
        route("GET /trips", 200, () -> get("/api/trips"), Caller.ADMIN),
        route(
            "GET /trips/{token}",
            200,
            () -> get("/api/trips/{token}", trip),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "PATCH /trips/{token}",
            200,
            () -> json(patch("/api/trips/{token}", trip), "{}"),
            Caller.ADMIN,
            Caller.DRIVER),
        route("DELETE /trips/{token}", 204, () -> delete("/api/trips/{token}", trip), Caller.ADMIN),
        route(
            "POST /trips/{token}/restore",
            200,
            () -> post("/api/trips/{token}/restore", removedTrip),
            Caller.ADMIN),
        route(
            "POST /drivers/me/trips/start",
            200,
            () -> json(post("/api/drivers/me/trips/start"), "{\"shift\": \"MORNING\"}"),
            Caller.DRIVER,
            Caller.OTHER_DRIVER),
        route(
            "POST /drivers/me/trips/finish",
            409,
            () -> json(post("/api/drivers/me/trips/finish"), "{\"shift\": \"MORNING\"}"),
            Caller.DRIVER,
            Caller.OTHER_DRIVER));
  }

  private TripModel createTrip(OperationShift shift) {
    TripModel created = new TripModel();
    created.setDriver(driver);
    created.setServiceDate(LocalDate.of(2026, 3, 2));
    created.setShift(shift);
    return trips.save(created);
  }
}
