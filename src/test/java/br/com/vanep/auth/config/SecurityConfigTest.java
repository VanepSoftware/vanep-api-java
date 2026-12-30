package br.com.vanep.auth.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;

class SecurityConfigTest {

  private final JwtAuthenticationConverter converter =
      new SecurityConfig().jwtAuthenticationConverter();

  private Jwt jwtWithClaims(Map<String, Object> claims) {
    return Jwt.withTokenValue("token")
        .header("alg", "RS256")
        .issuedAt(Instant.now())
        .expiresAt(Instant.now().plusSeconds(60))
        .claims(map -> map.putAll(claims))
        .build();
  }

  @Test
  void theUserTypeInTheTokenBecomesAnAuthority() {
    assertThat(findAuthorities(Map.of("sub", "user@vanep.com", "roles", List.of("ROLE_ADMIN"))))
        .contains("ROLE_ADMIN");
  }

  @Test
  void aTokenIssuedWithPermissionsBeforeTheDeployGrantsNoneOfThem() {
    assertThat(
            findAuthorities(
                Map.of(
                    "sub", "user@vanep.com",
                    "roles", List.of("ROLE_ADMIN"),
                    "permissions", List.of("list_roles"))))
        .contains("ROLE_ADMIN")
        .doesNotContain("list_roles");
  }

  private List<String> findAuthorities(Map<String, Object> claims) {
    return converter.convert(jwtWithClaims(claims)).getAuthorities().stream()
        .map(authority -> authority.getAuthority())
        .toList();
  }
}
