package br.com.vanep.auth.security;

import br.com.vanep.shared.error.ApiProblemException;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

public final class SecurityHelper {

  private SecurityHelper() {
    // Utility class
  }

  public static Optional<String> getCallerUid(Authentication authentication) {
    if (authentication instanceof JwtAuthenticationToken jwtAuth) {
      return Optional.ofNullable(jwtAuth.getToken().getClaimAsString("uid"))
          .filter(uid -> !uid.isBlank());
    }
    return Optional.empty();
  }

  public static boolean isAdmin(Authentication authentication) {
    return hasAuthority(authentication, "ROLE_ADMIN");
  }

  public static boolean isDriver(Authentication authentication) {
    return hasAuthority(authentication, "ROLE_DRIVER");
  }

  public static boolean isClient(Authentication authentication) {
    return hasAuthority(authentication, "ROLE_CLIENT");
  }

  public static boolean isAssistant(Authentication authentication) {
    return hasAuthority(authentication, "ROLE_ASSISTANT");
  }

  private static boolean hasAuthority(Authentication authentication, String authority) {
    return authentication != null
        && authentication.getAuthorities().stream()
            .anyMatch(granted -> authority.equals(granted.getAuthority()));
  }

  public static String requireCallerUid(Authentication authentication) {
    return getCallerUid(authentication)
        .orElseThrow(() -> ApiProblemException.unauthorized("auth.unauthenticated"));
  }
}
