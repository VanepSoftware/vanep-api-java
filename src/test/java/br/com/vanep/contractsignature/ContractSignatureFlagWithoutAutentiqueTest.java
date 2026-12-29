package br.com.vanep.contractsignature;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.featureflag.enums.FeatureFlag;
import br.com.vanep.featureflag.service.FeatureFlagService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest(
    properties = {
      "vanep.signature.autentique.api-token=",
      "spring.datasource.url=jdbc:h2:mem:without-autentique;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE"
    })
@ActiveProfiles("test")
@Sql(
    statements = "delete from feature_flag",
    executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class ContractSignatureFlagWithoutAutentiqueTest {

  @Autowired private WebApplicationContext context;
  @Autowired private FeatureFlagService featureFlags;

  @Test
  void theFlagCannotBeTurnedOnWithoutTheApiToken() throws Exception {
    update("{\"enabled\":true}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("contract.signature.not_configured"));

    assertThat(featureFlags.isEnabledFor(FeatureFlag.CONTRACT_SIGNATURE, "carlos-uid")).isFalse();
  }

  @Test
  void theFlagCanStillBeTurnedOff() throws Exception {
    update("{\"enabled\":false}").andExpect(status().isOk());
  }

  private ResultActions update(String body) throws Exception {
    return MockMvcBuilders.webAppContextSetup(context)
        .apply(springSecurity())
        .build()
        .perform(
            put("/api/feature-flags/settings/CONTRACT_SIGNATURE")
                .with(
                    jwt()
                        .jwt(token -> token.claim("uid", "admin-uid"))
                        .authorities(new SimpleGrantedAuthority("update_feature_flag")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
  }
}
