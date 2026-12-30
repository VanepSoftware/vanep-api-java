package br.com.vanep.featureflag.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class CallerUidUserProviderTest {

  private final CallerUidUserProvider provider = new CallerUidUserProvider();

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void identifiesTheCallerByUidAndNotBySubject() {
    Jwt jwt =
        Jwt.withTokenValue("token")
            .header("alg", "none")
            .subject("maria@example.com")
            .claim("uid", "maria-uid")
            .build();
    SecurityContextHolder.getContext()
        .setAuthentication(new JwtAuthenticationToken(jwt, List.of()));

    assertThat(provider.getCurrentUser())
        .isNotNull()
        .satisfies(user -> assertThat(user.getName()).isEqualTo("maria-uid"));
  }

  @Test
  void hasNoUserOutsideARequest() {
    assertThat(provider.getCurrentUser()).isNull();
  }
}
