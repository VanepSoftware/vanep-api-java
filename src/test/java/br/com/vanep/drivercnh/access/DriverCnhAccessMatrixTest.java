package br.com.vanep.drivercnh.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.drivercnh.model.DriverCnhModel;
import br.com.vanep.drivercnh.repository.DriverCnhRepository;
import br.com.vanep.shared.access.AccessMatrixSupport;
import br.com.vanep.shared.access.CallerJwt;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;

class DriverCnhAccessMatrixTest extends AccessMatrixSupport {

  @Autowired private DriverCnhRepository cnhs;

  private String cnh;
  private String removedCnh;
  private String otherCnh;

  @Override
  protected void createRecords() {
    DriverCnhModel removed = createCnh(driver);
    removedCnh = removed.getToken();
    cnhs.delete(removed);
    cnh = createCnh(driver).getToken();
    otherCnh = createCnh(otherDriver).getToken();
  }

  @Override
  protected List<Route> routes() {
    return List.of(
        route(
            "POST /driver-cnhs",
            409,
            () -> multipart("/api/driver-cnhs").file(pdf()).param("driverToken", driver.getToken()),
            Caller.ADMIN,
            Caller.DRIVER,
            Caller.OTHER_DRIVER),
        route(
            "GET /driver-cnhs",
            200,
            () -> get("/api/driver-cnhs"),
            Caller.ADMIN,
            Caller.DRIVER,
            Caller.OTHER_DRIVER),
        route(
            "GET /driver-cnhs/{token}",
            200,
            () -> get("/api/driver-cnhs/{token}", cnh),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "DELETE /driver-cnhs/{token}",
            204,
            () -> delete("/api/driver-cnhs/{token}", cnh),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "PUT /driver-cnhs/{token}/status",
            200,
            () -> json(put("/api/driver-cnhs/{token}/status", cnh), REJECTION),
            Caller.ADMIN),
        route(
            "PUT /driver-cnhs/{token}/data",
            409,
            () -> json(put("/api/driver-cnhs/{token}/data", cnh), "{\"version\": 0}"),
            Caller.ADMIN),
        route(
            "POST /driver-cnhs/{token}/restore",
            409,
            () -> post("/api/driver-cnhs/{token}/restore", removedCnh),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "POST /driver-cnhs/{token}/file",
            400,
            () -> upload("/api/driver-cnhs/{token}/file", cnh),
            Caller.ADMIN,
            Caller.DRIVER),
        route(
            "GET /driver-cnhs/{token}/file",
            404,
            () -> get("/api/driver-cnhs/{token}/file", cnh),
            Caller.ADMIN,
            Caller.DRIVER));
  }

  @Test
  void eachDriverListsOnlyTheirOwnCnh() throws Exception {
    mockMvc
        .perform(get("/api/driver-cnhs").with(CallerJwt.of(driver.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].token").value(cnh));
    mockMvc
        .perform(get("/api/driver-cnhs").with(CallerJwt.of(otherDriver.getUser())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(1))
        .andExpect(jsonPath("$[0].token").value(otherCnh));
  }

  @Test
  void aDriverNeverSendsACnhInTheNameOfAnother() throws Exception {
    cnhs.delete(cnhs.findByToken(cnh).orElseThrow());

    mockMvc
        .perform(
            multipart("/api/driver-cnhs")
                .file(pdf())
                .param("driverToken", otherDriver.getToken())
                .with(CallerJwt.of(driver.getUser())))
        .andExpect(status().isCreated());

    assertThat(cnhs.findByDriverIdAndSupersededAtIsNull(driver.getId())).hasSize(1);
    assertThat(cnhs.findByDriverIdAndSupersededAtIsNull(otherDriver.getId()))
        .extracting(found -> found.getToken())
        .containsExactly(otherCnh);
  }

  private DriverCnhModel createCnh(DriverModel owner) {
    DriverCnhModel created = new DriverCnhModel();
    created.setDriver(owner);
    return cnhs.save(created);
  }

  private static MockMultipartFile pdf() {
    return new MockMultipartFile(
        "file",
        "cnh.pdf",
        "application/pdf",
        "%PDF-1.4\n%%EOF\n".getBytes(StandardCharsets.US_ASCII));
  }
}
