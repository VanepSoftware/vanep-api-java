package br.com.vanep.auth.security;

import br.com.vanep.auth.config.SecurityConfig;
import br.com.vanep.auth.oauth.grant.MobileAuthorizationGrantTypes;
import br.com.vanep.shared.error.ApiProblemResponseWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

// Must run before Spring Security: its chain answers /login and /oauth2/token itself and never
// hands those requests to a filter ordered after it.
@Component
@Order(SecurityFilterProperties.DEFAULT_FILTER_ORDER - 1)
public class RateLimitingFilter extends OncePerRequestFilter {

  private static final String TOKEN_PATH = "/oauth2/token";

  private static final Set<String> LIMITED_PATHS =
      Set.of(
          "/login",
          "/signup/client",
          "/signup/driver",
          "/signup/assistant",
          "/forgot-password",
          "/reset-password",
          "/verify-email/resend",
          TOKEN_PATH);

  private static final String LIMITED_PATH_PREFIX = "/api/auth/";

  private final RateLimiter rateLimiter;
  private final ApiProblemResponseWriter problemWriter;

  @Autowired
  public RateLimitingFilter(
      @Qualifier("authRateLimiter") RateLimiter rateLimiter,
      ApiProblemResponseWriter problemWriter) {
    this.rateLimiter = rateLimiter;
    this.problemWriter = problemWriter;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !HttpMethod.POST.matches(request.getMethod())
        || !isLimited(request.getRequestURI())
        || isTokenRequestWithoutPassword(request);
  }

  // The web frontend's server exchanges codes and refreshes tokens for every web user from one
  // IP; only the password grant can be used to guess credentials, so it is the only one limited.
  static boolean isTokenRequestWithoutPassword(HttpServletRequest request) {
    return TOKEN_PATH.equals(request.getRequestURI())
        && !MobileAuthorizationGrantTypes.PASSWORD
            .getValue()
            .equals(request.getParameter(OAuth2ParameterNames.GRANT_TYPE));
  }

  private static boolean isLimited(String path) {
    return LIMITED_PATHS.contains(path) || path.startsWith(LIMITED_PATH_PREFIX);
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    // Never read a forwarding header here: the caller controls it. Only the trusted
    // proxy configured in server.tomcat.remoteip may rewrite getRemoteAddr().
    String key = request.getRemoteAddr() + "|" + request.getRequestURI();
    if (!rateLimiter.tryAcquire(key)) {
      if (SecurityConfig.API_REQUEST_MATCHER.matches(request)) {
        problemWriter.write(
            request, response, HttpStatus.TOO_MANY_REQUESTS, "request.rate_limited");
        return;
      }
      response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
      response.setContentType("text/plain;charset=UTF-8");
      response.getWriter().write("Muitas tentativas. Tente novamente em instantes.");
      return;
    }
    filterChain.doFilter(request, response);
  }
}
