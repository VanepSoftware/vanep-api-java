package br.com.vanep.country.access;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import br.com.vanep.country.model.CountryModel;
import br.com.vanep.country.repository.CountryRepository;
import br.com.vanep.shared.access.AccessMatrixSupport;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;

class CountryAccessMatrixTest extends AccessMatrixSupport {

  private static final String BODY =
      """
      {"name": "Chile", "isoCode": "CL", "phoneCode": "+56", "currency": "CLP"}
      """;

  @Autowired private CountryRepository countries;

  private String country;

  @Override
  protected void createRecords() {
    CountryModel created = new CountryModel();
    created.setName("Brasil");
    created.setIsoCode("BR");
    created.setPhoneCode("+55");
    created.setCurrency("BRL");
    created.setLocale("pt-BR");
    country = countries.save(created).getToken();
  }

  @Override
  protected List<Route> routes() {
    return List.of(
        route("POST /countries", 201, () -> json(post("/api/countries"), BODY), Caller.ADMIN),
        route("GET /countries", 200, () -> get("/api/countries"), Caller.ADMIN),
        route(
            "GET /countries/{token}",
            200,
            () -> get("/api/countries/{token}", country),
            Caller.ADMIN),
        route(
            "PUT /countries/{token}",
            200,
            () -> json(put("/api/countries/{token}", country), BODY),
            Caller.ADMIN),
        route(
            "DELETE /countries/{token}",
            204,
            () -> delete("/api/countries/{token}", country),
            Caller.ADMIN),
        route(
            "POST /countries/{token}/restore",
            409,
            () -> post("/api/countries/{token}/restore", country),
            Caller.ADMIN));
  }
}
