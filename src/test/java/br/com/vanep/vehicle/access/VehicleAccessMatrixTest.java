package br.com.vanep.vehicle.access;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.shared.access.AccessMatrixSupport;
import br.com.vanep.vehicle.model.VehicleModel;
import br.com.vanep.vehicle.repository.VehicleRepository;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;

class VehicleAccessMatrixTest extends AccessMatrixSupport {

  private static final Caller[] ANYONE = {
    Caller.ADMIN,
    Caller.DRIVER,
    Caller.OTHER_DRIVER,
    Caller.CLIENT,
    Caller.OTHER_CLIENT,
    Caller.ASSISTANT,
    Caller.OTHER_ASSISTANT
  };

  @Autowired private VehicleRepository vehicles;

  private String van;
  private String removedVan;
  private String vanInTheSearch;

  @Override
  protected void createRecords() {
    van = createVehicle(driver, "ABC1D21").getToken();
    VehicleModel removed = createVehicle(driver, "ABC1D22");
    removedVan = removed.getToken();
    vehicles.delete(removed);
    otherDriver.setApprovalStatus(DriverApprovalStatus.APPROVED);
    otherDriver = drivers.save(otherDriver);
    vanInTheSearch = createVehicle(otherDriver, "ABC1D23").getToken();
  }

  @Override
  protected List<Route> routes() {
    return List.of(
        route("POST /vehicles", 201, () -> json(post("/api/vehicles"), body()), Caller.ADMIN),
        route("GET /vehicles", 200, () -> get("/api/vehicles"), Caller.ADMIN),
        route(
            "GET /vehicles/{token}",
            200,
            () -> get("/api/vehicles/{token}", van),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "PUT /vehicles/{token}",
            200,
            () -> json(put("/api/vehicles/{token}", van), body()),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "DELETE /vehicles/{token}",
            204,
            () -> delete("/api/vehicles/{token}", van),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "POST /vehicles/{token}/restore",
            200,
            () -> post("/api/vehicles/{token}/restore", removedVan),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "POST /vehicles/{token}/photo-front",
            400,
            () -> upload("/api/vehicles/{token}/photo-front", van),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "POST /vehicles/{token}/photo-side",
            400,
            () -> upload("/api/vehicles/{token}/photo-side", van),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "GET /vehicles/{token}/photo-front",
            404,
            () -> get("/api/vehicles/{token}/photo-front", van),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "GET /vehicles/{token}/photo-side",
            404,
            () -> get("/api/vehicles/{token}/photo-side", van),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "GET /vehicles/{token}/photo-front of a van in the search",
            404,
            () -> get("/api/vehicles/{token}/photo-front", vanInTheSearch),
            ANYONE),
        route(
            "GET /vehicles/{token}/photo-side of a van in the search",
            404,
            () -> get("/api/vehicles/{token}/photo-side", vanInTheSearch),
            ANYONE));
  }

  private String body() {
    return """
        {"driverToken": "%s", "plate": "XYZ1D23", "brand": "Renault", "model": "Master",
         "manufactureYear": 2022, "color": "Branca", "capacity": 15}
        """
        .formatted(driver.getToken());
  }

  private VehicleModel createVehicle(DriverModel owner, String plate) {
    VehicleModel vehicle = new VehicleModel();
    vehicle.setDriver(owner);
    vehicle.setPlate(plate);
    vehicle.setBrand("Renault");
    vehicle.setModel("Master");
    vehicle.setManufactureYear(2022);
    vehicle.setColor("Branca");
    vehicle.setCapacity(15);
    return vehicles.save(vehicle);
  }
}
