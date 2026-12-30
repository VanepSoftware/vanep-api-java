package br.com.vanep.auth.security;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@ActiveProfiles("test")
class TamperedTokenTest {

  private static final String ADMIN_ROUTE = "/api/drivers/pending";

  @Autowired private WebApplicationContext context;
  @Autowired private JWKSource<SecurityContext> keys;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  void aSignedTokenIsAcceptedWithTheUserTypeItCarries() throws Exception {
    callAdminRoute(sign("ROLE_ADMIN")).andExpect(status().isOk());
    callAdminRoute(sign("ROLE_DRIVER")).andExpect(status().isForbidden());
  }

  @Test
  void changingTheUserTypeWithoutSigningAgainIsUnauthorized() throws Exception {
    callAdminRoute(replaceRole(sign("ROLE_DRIVER"), "ROLE_DRIVER", "ROLE_ADMIN"))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("auth.unauthenticated"));
  }

  private ResultActions callAdminRoute(String token) throws Exception {
    return mockMvc.perform(get(ADMIN_ROUTE).header("Authorization", "Bearer " + token));
  }

  private String sign(String role) {
    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .subject("caller")
            .claim("uid", "caller-uid")
            .claim("roles", List.of(role))
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(60))
            .build();
    return new NimbusJwtEncoder(keys).encode(JwtEncoderParameters.from(claims)).getTokenValue();
  }

  private static String replaceRole(String token, String from, String to) {
    String[] parts = token.split("\\.");
    String payload =
        new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)
            .replace(from, to);
    parts[1] =
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
    return String.join(".", parts);
  }
}
