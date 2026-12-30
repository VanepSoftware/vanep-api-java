package br.com.vanep.auth.oauth;

import br.com.vanep.auth.security.VanepUserDetails;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

@Component
public class PrincipalUserTokenResolver {

  public Optional<String> resolve(@Nullable Authentication authentication) {
    if (authentication == null) {
      return Optional.empty();
    }
    Object principal = authentication.getPrincipal();
    String token = null;
    if (principal instanceof VanepUserDetails userDetails) {
      token = userDetails.getUserToken();
    } else if (principal instanceof OidcUser oidcUser && oidcUser.getUserInfo() != null) {
      token = oidcUser.getUserInfo().getClaimAsString("uid");
    }
    if (token == null || token.isBlank()) {
      return Optional.empty();
    }
    return Optional.of(token);
  }
}
