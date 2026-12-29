package br.com.vanep.auth.config;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.auth.security.UserTypePermissions;
import br.com.vanep.user.enums.UserType;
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

  private List<String> authoritiesOf(Map<String, Object> claims) {
    return converter.convert(jwtWithClaims(claims)).getAuthorities().stream()
        .map(authority -> authority.getAuthority())
        .toList();
  }

  @Test
  void userTypeClaimGrantsThePermissionsDefinedInCode() {
    assertThat(authoritiesOf(Map.of("sub", "user@vanep.com", "user_type", "CLIENT")))
        .containsAll(UserTypePermissions.findValuesByType(UserType.CLIENT))
        .doesNotContain("approve_driver", "start_trip");
  }

  @Test
  void rolesClaimAndUserTypeBothBecomeAuthorities() {
    assertThat(
            authoritiesOf(
                Map.of(
                    "sub", "user@vanep.com",
                    "roles", List.of("ROLE_ADMIN"),
                    "user_type", "ADMIN")))
        .contains("ROLE_ADMIN")
        .containsAll(UserTypePermissions.findValuesByType(UserType.ADMIN));
  }

  @Test
  void permissionsClaimOfAnOlderTokenIsIgnored() {
    assertThat(
            authoritiesOf(
                Map.of(
                    "sub", "user@vanep.com",
                    "user_type", "CLIENT",
                    "permissions", List.of("approve_driver"))))
        .contains("show_dependent")
        .doesNotContain("approve_driver");
  }

  @Test
  void missingOrUnknownUserTypeGrantsNoPermission() {
    assertThat(authoritiesOf(Map.of("sub", "user@vanep.com")))
        .doesNotContainAnyElementsOf(UserTypePermissions.findValuesByType(UserType.ADMIN));
    assertThat(authoritiesOf(Map.of("sub", "user@vanep.com", "user_type", "MANAGER")))
        .doesNotContainAnyElementsOf(UserTypePermissions.findValuesByType(UserType.ADMIN));
  }
}
