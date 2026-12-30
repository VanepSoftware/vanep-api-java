package br.com.vanep.featureflag.access;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import br.com.vanep.featureflag.enums.FeatureFlag;
import br.com.vanep.shared.access.AccessMatrixSupport;
import java.util.List;

class FeatureFlagAccessMatrixTest extends AccessMatrixSupport {

  @Override
  protected void createRecords() {}

  @Override
  protected List<Route> routes() {
    return List.of(
        route(
            "GET /feature-flags/settings",
            200,
            () -> get("/api/feature-flags/settings"),
            Caller.ADMIN),
        route(
            "PUT /feature-flags/settings/{name}",
            200,
            () ->
                json(
                    put("/api/feature-flags/settings/{name}", FeatureFlag.values()[0].name()),
                    "{\"enabled\": false}"),
            Caller.ADMIN));
  }
}
