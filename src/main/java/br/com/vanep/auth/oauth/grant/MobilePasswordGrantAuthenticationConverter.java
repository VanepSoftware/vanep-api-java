package br.com.vanep.auth.oauth.grant;

import br.com.vanep.auth.web.RegistrationService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.web.authentication.AuthenticationConverter;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

public final class MobilePasswordGrantAuthenticationConverter implements AuthenticationConverter {

  // OAuth2ParameterNames dropped these with the OAuth 2.1 removal of the password grant, but the
  // parameter names on the wire stay the ones every client library already knows.
  private static final String USERNAME = "username";
  private static final String PASSWORD = "password";

  @Override
  public @Nullable Authentication convert(HttpServletRequest request) {
    if (!MobileAuthorizationGrantTypes.PASSWORD
        .getValue()
        .equals(request.getParameter(OAuth2ParameterNames.GRANT_TYPE))) {
      return null;
    }
    String username = request.getParameter(USERNAME);
    String password = request.getParameter(PASSWORD);
    if (!StringUtils.hasText(username) || !StringUtils.hasText(password)) {
      throw new OAuth2AuthenticationException(new OAuth2Error(OAuth2ErrorCodes.INVALID_REQUEST));
    }
    Authentication clientPrincipal = SecurityContextHolder.getContext().getAuthentication();
    Assert.notNull(clientPrincipal, "clientPrincipal cannot be null");
    String normalizedEmail = Objects.requireNonNull(RegistrationService.normalizeEmail(username));
    return new MobilePasswordGrantAuthenticationToken(clientPrincipal, normalizedEmail, password);
  }
}
