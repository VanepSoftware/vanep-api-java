package br.com.vanep.shared.access;

import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;

/**
 * The signed-in caller of a test, with only what a route may rely on: the uid and the user type.
 */
public final class CallerJwt {

  private CallerJwt() {}

  public static JwtRequestPostProcessor of(UserType type, String uid) {
    return of(type, uid, uid);
  }

  public static JwtRequestPostProcessor of(UserType type, String uid, String subject) {
    return SecurityMockMvcRequestPostProcessors.jwt()
        .jwt(token -> token.claim("uid", uid).subject(subject))
        .authorities(authoritiesOf(type));
  }

  public static JwtRequestPostProcessor withoutUid(UserType type) {
    return SecurityMockMvcRequestPostProcessors.jwt().authorities(authoritiesOf(type));
  }

  public static JwtRequestPostProcessor of(UserModel user) {
    return of(user.getType(), user.getToken());
  }

  public static Authentication authenticationOf(UserType type, String uid) {
    Jwt jwt = Jwt.withTokenValue("jwt").header("alg", "none").claim("uid", uid).build();
    return new JwtAuthenticationToken(jwt, authoritiesOf(type));
  }

  private static List<GrantedAuthority> authoritiesOf(UserType type) {
    return List.of(new SimpleGrantedAuthority("ROLE_" + type.name()));
  }
}
