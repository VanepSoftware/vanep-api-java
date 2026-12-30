package br.com.vanep.vehicledocument.access;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import br.com.vanep.schooltransportcredential.SchoolTransportCredentialFixtures;
import br.com.vanep.shared.access.AccessMatrixSupport;
import br.com.vanep.shared.document.enums.DocumentStatus;
import br.com.vanep.vehicle.model.VehicleModel;
import br.com.vanep.vehicledocument.enums.VehicleDocumentType;
import br.com.vanep.vehicledocument.model.VehicleDocumentModel;
import br.com.vanep.vehicledocument.repository.VehicleDocumentRepository;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;

class VehicleDocumentAccessMatrixTest extends AccessMatrixSupport {

  @Autowired private VehicleDocumentRepository documents;

  private String van;
  private String document;
  private String removedDocument;

  @Override
  protected void createRecords() {
    SchoolTransportCredentialFixtures fixtures = new SchoolTransportCredentialFixtures(context);
    VehicleModel vehicle = fixtures.createVehicle(driver, "ABC1D21");
    van = vehicle.getToken();
    document = createDocument(fixtures, vehicle, VehicleDocumentType.CRLV).getToken();
    VehicleDocumentModel removed =
        createDocument(fixtures, vehicle, VehicleDocumentType.VEHICLE_INSPECTION);
    removedDocument = removed.getToken();
    documents.delete(removed);
  }

  @Override
  protected List<Route> routes() {
    return List.of(
        route(
            "GET /vehicles/{token}/documents",
            200,
            () -> get("/api/vehicles/{token}/documents", van),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "POST /vehicles/{token}/documents",
            409,
            () -> upload("/api/vehicles/{token}/documents", van).param("documentType", "CRLV"),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "GET /vehicle-documents/{token}",
            200,
            () -> get("/api/vehicle-documents/{token}", document),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "PUT /vehicle-documents/{token}/status",
            200,
            () -> json(put("/api/vehicle-documents/{token}/status", document), REJECTION),
            Caller.ADMIN),
        route(
            "PUT /vehicle-documents/{token}/data",
            409,
            () -> json(put("/api/vehicle-documents/{token}/data", document), "{\"version\": 0}"),
            Caller.ADMIN),
        route(
            "DELETE /vehicle-documents/{token}",
            204,
            () -> delete("/api/vehicle-documents/{token}", document),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "POST /vehicle-documents/{token}/restore",
            200,
            () -> post("/api/vehicle-documents/{token}/restore", removedDocument),
            Caller.ADMIN),
        route(
            "POST /vehicle-documents/{token}/file",
            400,
            () -> upload("/api/vehicle-documents/{token}/file", document),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "GET /vehicle-documents/{token}/file",
            404,
            () -> get("/api/vehicle-documents/{token}/file", document),
            Caller.ADMIN,
            Caller.DRIVER));
  }

  private static VehicleDocumentModel createDocument(
      SchoolTransportCredentialFixtures fixtures, VehicleModel vehicle, VehicleDocumentType type) {
    return fixtures.createVehicleDocument(vehicle, type, null, DocumentStatus.PENDING);
  }
}
