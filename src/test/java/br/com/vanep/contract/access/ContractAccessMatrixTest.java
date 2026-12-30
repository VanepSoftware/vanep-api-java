package br.com.vanep.contract.access;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.shared.access.AccessMatrixSupport;
import br.com.vanep.vehicle.model.VehicleModel;
import br.com.vanep.vehicle.repository.VehicleRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;

class ContractAccessMatrixTest extends AccessMatrixSupport {

  @Autowired private ContractRepository contracts;
  @Autowired private VehicleRepository vehicles;

  private String link;
  private String contract;
  private String removedContract;
  private String vehicle;

  @Override
  protected void createRecords() {
    ClientDriverModel created = createLink(client, driver);
    link = created.getToken();
    contract = createContract(created).getToken();
    ContractModel removed = createContract(created);
    removedContract = removed.getToken();
    contracts.delete(removed);
    vehicle = createVehicle().getToken();
  }

  @Override
  protected List<Route> routes() {
    return List.of(
        route("GET /contracts", 200, () -> get("/api/contracts"), Caller.ADMIN),
        route(
            "GET /contracts/{token}",
            200,
            () -> get("/api/contracts/{token}", contract),
            Caller.ADMIN,
            Caller.DRIVER,
            Caller.CLIENT),
        route(
            "PATCH /contracts/{token}",
            200,
            () -> json(patch("/api/contracts/{token}", contract), "{}"),
            Caller.ADMIN),
        route(
            "DELETE /contracts/{token}",
            204,
            () -> delete("/api/contracts/{token}", contract),
            Caller.ADMIN),
        route(
            "POST /contracts/{token}/restore",
            200,
            () -> post("/api/contracts/{token}/restore", removedContract),
            Caller.ADMIN),
        route(
            "GET /client-drivers/{token}/contracts",
            200,
            () -> get("/api/client-drivers/{token}/contracts", link),
            Caller.ADMIN,
            Caller.DRIVER,
            Caller.CLIENT),
        route(
            "GET /contracts/{token}/document",
            404,
            () -> get("/api/contracts/{token}/document", contract),
            Caller.ADMIN,
            Caller.DRIVER,
            Caller.CLIENT),
        route(
            "GET /contracts/{token}/document/signed",
            404,
            () -> get("/api/contracts/{token}/document/signed", contract),
            Caller.ADMIN,
            Caller.DRIVER,
            Caller.CLIENT),
        route(
            "GET /contracts/{token}/summary",
            404,
            () -> get("/api/contracts/{token}/summary", contract),
            Caller.ADMIN,
            Caller.DRIVER,
            Caller.CLIENT),
        route(
            "POST /contracts/{token}/document/retry",
            404,
            () -> post("/api/contracts/{token}/document/retry", contract),
            Caller.ADMIN),
        route(
            "GET /contracts/{token}/signature-link",
            409,
            () -> get("/api/contracts/{token}/signature-link", contract),
            Caller.DRIVER,
            Caller.CLIENT),
        route(
            "POST /contracts/{token}/refuse",
            422,
            () -> json(post("/api/contracts/{token}/refuse", contract), "{\"reason\": \"OTHER\"}"),
            Caller.DRIVER,
            Caller.CLIENT),
        route(
            "POST /contracts/{token}/signature/retry",
            409,
            () -> post("/api/contracts/{token}/signature/retry", contract),
            Caller.ADMIN),
        route(
            "GET /vehicles/{token}/school-transport-credentials",
            200,
            () -> get("/api/vehicles/{token}/school-transport-credentials", vehicle),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "GET /contracts/{token}/school-transport-credentials",
            200,
            () -> get("/api/contracts/{token}/school-transport-credentials", contract),
            Caller.DRIVER,
            Caller.CLIENT));
  }

  private ContractModel createContract(ClientDriverModel owner) {
    ContractModel created = new ContractModel();
    created.setClientDriver(owner);
    created.setStatus(ContractStatus.ENDED);
    created.setStartsOn(LocalDate.of(2025, 2, 1));
    created.setEndsOn(LocalDate.of(2025, 11, 30));
    created.setTotalAmount(BigDecimal.valueOf(1000));
    created.setInstallments(10);
    created.setDueDay(5);
    return contracts.save(created);
  }

  private VehicleModel createVehicle() {
    VehicleModel created = new VehicleModel();
    created.setDriver(driver);
    created.setPlate("ABC1D23");
    created.setBrand("Renault");
    created.setModel("Master");
    created.setManufactureYear(2022);
    created.setColor("Branca");
    created.setCapacity(15);
    return vehicles.save(created);
  }
}
