package br.com.vanep.school.access;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import br.com.vanep.school.model.SchoolModel;
import br.com.vanep.school.repository.SchoolRepository;
import br.com.vanep.shared.access.AccessMatrixSupport;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;

class SchoolAccessMatrixTest extends AccessMatrixSupport {

  private static final String BODY = "{\"name\": \"Escola Estadual\"}";

  @Autowired private SchoolRepository schools;

  private String school;

  @Override
  protected void createRecords() {
    SchoolModel created = new SchoolModel();
    created.setName("Escola Municipal");
    school = schools.save(created).getToken();
  }

  @Override
  protected List<Route> routes() {
    return List.of(
        route("GET /schools", 200, () -> get("/api/schools"), Caller.ADMIN),
        route("GET /schools/{token}", 200, () -> get("/api/schools/{token}", school), Caller.ADMIN),
        route("POST /schools", 201, () -> json(post("/api/schools"), BODY), Caller.ADMIN),
        route(
            "PATCH /schools/{token}",
            200,
            () -> json(patch("/api/schools/{token}", school), BODY),
            Caller.ADMIN),
        route(
            "DELETE /schools/{token}",
            204,
            () -> delete("/api/schools/{token}", school),
            Caller.ADMIN),
        route(
            "POST /schools/{token}/restore",
            409,
            () -> post("/api/schools/{token}/restore", school),
            Caller.ADMIN));
  }
}
