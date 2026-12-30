package br.com.vanep.auth.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.auth.security.VanepUserDetails;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

class PrincipalUserTokenResolverTest {

  private final PrincipalUserTokenResolver resolver = new PrincipalUserTokenResolver();

  @Test
  void resolvesTokenFromVanepUserDetails() {
    VanepUserDetails details =
        new VanepUserDetails(
            "a@vanep.com",
            "hash",
            "usr-tok-1",
            true,
            true,
            List.of(new SimpleGrantedAuthority("ROLE_CLIENT")));
    var auth =
        UsernamePasswordAuthenticationToken.authenticated(details, null, details.getAuthorities());

    assertThat(resolver.resolve(auth)).contains("usr-tok-1");
  }

  @Test
  void returnsEmptyWhenVanepUserDetailsHasNoToken() {
    VanepUserDetails details =
        new VanepUserDetails(
            "a@vanep.com",
            "hash",
            null,
            true,
            true,
            List.of(new SimpleGrantedAuthority("ROLE_CLIENT")));
    var auth =
        UsernamePasswordAuthenticationToken.authenticated(details, null, details.getAuthorities());

    assertThat(resolver.resolve(auth)).isEmpty();
  }

  @Test
  void resolvesTokenFromOidcUserUidClaim() {
    OidcIdToken idToken =
        new OidcIdToken(
            "id-tok",
            Instant.now(),
            Instant.now().plusSeconds(300),
            Map.of("sub", "google-123", "email", "a@vanep.com"));
    OidcUserInfo userInfo =
        new OidcUserInfo(Map.of("sub", "google-123", "email", "a@vanep.com", "uid", "usr-tok-2"));
    DefaultOidcUser oidcUser =
        new DefaultOidcUser(
            List.of(new SimpleGrantedAuthority("ROLE_ADMIN")), idToken, userInfo, "email");
    var auth =
        UsernamePasswordAuthenticationToken.authenticated(
            oidcUser, null, oidcUser.getAuthorities());

    assertThat(resolver.resolve(auth)).contains("usr-tok-2");
  }

  @Test
  void returnsEmptyWhenOidcUserHasNoUidClaim() {
    OidcIdToken idToken =
        new OidcIdToken(
            "id-tok",
            Instant.now(),
            Instant.now().plusSeconds(300),
            Map.of("sub", "google-123", "email", "a@vanep.com"));
    OidcUserInfo userInfo = new OidcUserInfo(Map.of("sub", "google-123", "email", "a@vanep.com"));
    DefaultOidcUser oidcUser =
        new DefaultOidcUser(
            List.of(new SimpleGrantedAuthority("ROLE_PRE_REGISTER")), idToken, userInfo, "email");
    var auth =
        UsernamePasswordAuthenticationToken.authenticated(
            oidcUser, null, oidcUser.getAuthorities());

    assertThat(resolver.resolve(auth)).isEmpty();
  }

  @Test
  void returnsEmptyForStringPrincipal() {
    var auth = new TestingAuthenticationToken("a@vanep.com", null);

    assertThat(resolver.resolve(auth)).isEmpty();
  }

  @Test
  void returnsEmptyForNullAuthentication() {
    assertThat(resolver.resolve(null)).isEmpty();
  }
}
