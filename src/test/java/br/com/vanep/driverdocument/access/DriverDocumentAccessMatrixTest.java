package br.com.vanep.driverdocument.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.driverdocument.enums.DriverDocumentType;
import br.com.vanep.driverdocument.model.DriverDocumentModel;
import br.com.vanep.driverdocument.repository.DriverDocumentRepository;
import br.com.vanep.shared.access.AccessMatrixSupport;
import br.com.vanep.shared.access.CallerJwt;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;

class DriverDocumentAccessMatrixTest extends AccessMatrixSupport {

  @Autowired private DriverDocumentRepository documents;

  private String document;
  private String removedDocument;
  private String otherDocument;

  @Override
  protected void createRecords() {
    DriverDocumentModel removed = createDocument(driver);
    removedDocument = removed.getToken();
    documents.delete(removed);
    document = createDocument(driver).getToken();
    otherDocument = createDocument(otherDriver).getToken();
  }

  @Override
  protected List<Route> routes() {
    return List.of(
        route(
            "POST /driver-documents",
            409,
            () ->
                multipart("/api/driver-documents")
                    .file(pdf())
                    .param("documentType", "CRIMINAL_RECORD")
                    .param("driverToken", driver.getToken()),
            Caller.ADMIN,
            Caller.DRIVER,
            Caller.OTHER_DRIVER),
        route(
            "GET /driver-documents",
            200,
            () -> get("/api/driver-documents"),
            Caller.ADMIN,
            Caller.DRIVER,
            Caller.OTHER_DRIVER),
        route(
            "GET /driver-documents/{token}",
            200,
            () -> get("/api/driver-documents/{token}", document),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "DELETE /driver-documents/{token}",
            204,
            () -> delete("/api/driver-documents/{token}", document),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "PUT /driver-documents/{token}/status",
            200,
            () -> json(put("/api/driver-documents/{token}/status", document), REJECTION),
            Caller.ADMIN),
        route(
            "PUT /driver-documents/{token}/data",
            409,
            () -> json(put("/api/driver-documents/{token}/data", document), "{\"version\": 0}"),
            Caller.ADMIN),
        route(
            "POST /driver-documents/{token}/restore",
            409,
            () -> post("/api/driver-documents/{token}/restore", removedDocument),
            Caller.ADMIN),
        route(
            "POST /driver-documents/{token}/file",
            400,
            () -> upload("/api/driver-documents/{token}/file", document),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "GET /driver-documents/{token}/file",
            404,
            () -> get("/api/driver-documents/{token}/file", document),
            Caller.ADMIN,
            Caller.DRIVER));
  }

  @Test
  void eachDriverListsOnlyTheirOwnDocuments() throws Exception {
    mockMvc
        .perform(get("/api/driver-documents").with(CallerJwt.of(driver.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].token").value(document));
    mockMvc
        .perform(get("/api/driver-documents").with(CallerJwt.of(otherDriver.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].token").value(otherDocument));
  }

  @Test
  void filteringByAnotherDriverStillListsOnlyTheirOwn() throws Exception {
    mockMvc
        .perform(
            get("/api/driver-documents")
                .param("driverToken", otherDriver.getToken())
                .with(CallerJwt.of(driver.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].token").value(document));
  }

  @Test
  void aDriverNeverSendsADocumentInTheNameOfAnother() throws Exception {
    documents.delete(documents.findByToken(document).orElseThrow());

    mockMvc
        .perform(
            multipart("/api/driver-documents")
                .file(pdf())
                .param("documentType", "CRIMINAL_RECORD")
                .param("driverToken", otherDriver.getToken())
                .with(CallerJwt.of(driver.getUser())))
        .andExpect(status().isCreated());

    assertThat(documents.findByDriverIdAndSupersededAtIsNull(driver.getId())).hasSize(1);
    assertThat(documents.findByDriverIdAndSupersededAtIsNull(otherDriver.getId()))
        .extracting(found -> found.getToken())
        .containsExactly(otherDocument);
  }

  private DriverDocumentModel createDocument(DriverModel owner) {
    DriverDocumentModel created = new DriverDocumentModel();
    created.setDriver(owner);
    created.setDocumentType(DriverDocumentType.CRIMINAL_RECORD);
    return documents.save(created);
  }

  private static MockMultipartFile pdf() {
    return new MockMultipartFile(
        "file",
        "document.pdf",
        "application/pdf",
        "%PDF-1.4\n%%EOF\n".getBytes(StandardCharsets.US_ASCII));
  }
}
