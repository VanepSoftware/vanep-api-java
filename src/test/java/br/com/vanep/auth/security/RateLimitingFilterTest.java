package br.com.vanep.auth.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import br.com.vanep.shared.error.ApiProblemResponseWriter;
import br.com.vanep.shared.store.InMemoryCounterStore;
import jakarta.servlet.FilterChain;
import java.time.Clock;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

class RateLimitingFilterTest {

  @AfterEach
  void tearDown() {
    LocaleContextHolder.resetLocaleContext();
  }

  @Test
  void skipsNonLimitedPathsAndGets() {
    RateLimitingFilter filter =
        new RateLimitingFilter(mock(RateLimiter.class), mock(ApiProblemResponseWriter.class));
    assertThat(filter.shouldNotFilter(request("GET", "/login"))).isTrue();
    assertThat(filter.shouldNotFilter(request("POST", "/api/anything"))).isTrue();
    assertThat(filter.shouldNotFilter(request("POST", "/login"))).isFalse();
  }

  @Test
  void limitsThePasswordChangeButNotTheRestOfTheProfile() {
    RateLimitingFilter filter =
        new RateLimitingFilter(mock(RateLimiter.class), mock(ApiProblemResponseWriter.class));
    assertThat(filter.shouldNotFilter(request("POST", "/api/user/me/password"))).isFalse();
    assertThat(filter.shouldNotFilter(request("POST", "/api/user/me/email-change"))).isTrue();
  }

  @Test
  void allowsWhenUnderLimit() throws Exception {
    RateLimiter limiter = mock(RateLimiter.class);
    when(limiter.tryAcquire(org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
    RateLimitingFilter filter =
        new RateLimitingFilter(limiter, mock(ApiProblemResponseWriter.class));
    MockHttpServletResponse response = new MockHttpServletResponse();
    FilterChain chain = mock(FilterChain.class);

    filter.doFilter(request("POST", "/login"), response, chain);

    verify(chain).doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    assertThat(response.getStatus()).isEqualTo(HttpStatus.OK.value());
  }

  @Test
  void blocksWhenOverLimit() throws Exception {
    RateLimiter limiter = mock(RateLimiter.class);
    when(limiter.tryAcquire(org.mockito.ArgumentMatchers.anyString())).thenReturn(false);
    RateLimitingFilter filter =
        new RateLimitingFilter(limiter, mock(ApiProblemResponseWriter.class));
    MockHttpServletResponse response = new MockHttpServletResponse();
    FilterChain chain = mock(FilterChain.class);

    filter.doFilter(passwordGrantRequest(), response, chain);

    assertThat(response.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
    assertThat(response.getContentType()).startsWith(MediaType.TEXT_PLAIN_VALUE);
    verify(chain, never())
        .doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
  }

  @Test
  void limitsOnlyThePasswordGrantOnTheTokenEndpoint() {
    RateLimitingFilter filter =
        new RateLimitingFilter(mock(RateLimiter.class), mock(ApiProblemResponseWriter.class));
    MockHttpServletRequest refresh = request("POST", "/oauth2/token");
    refresh.addParameter("grant_type", "refresh_token");
    MockHttpServletRequest code = request("POST", "/oauth2/token");
    code.addParameter("grant_type", "authorization_code");

    assertThat(filter.shouldNotFilter(passwordGrantRequest())).isFalse();
    assertThat(filter.shouldNotFilter(refresh)).isTrue();
    assertThat(filter.shouldNotFilter(code)).isTrue();
    assertThat(filter.shouldNotFilter(request("POST", "/oauth2/token"))).isTrue();
  }

  @Test
  void limitsThePublicAuthApiPostsWithProblemDetail() throws Exception {
    LocaleContextHolder.setLocale(Locale.of("pt", "BR"));
    ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
    messages.setBasename("messages");
    messages.setDefaultEncoding("UTF-8");
    messages.setFallbackToSystemLocale(false);
    RateLimiter limiter =
        new RateLimiter(new InMemoryCounterStore(Clock.systemUTC()), "auth", true, 1, 60);
    RateLimitingFilter filter =
        new RateLimitingFilter(limiter, ApiProblemResponseWriter.withDefaults(messages));
    FilterChain chain = mock(FilterChain.class);
    assertThat(filter.shouldNotFilter(request("POST", "/api/auth/password/forgot"))).isFalse();
    assertThat(filter.shouldNotFilter(request("GET", "/api/auth/password/forgot"))).isTrue();

    filter.doFilter(
        request("POST", "/api/auth/password/forgot"), new MockHttpServletResponse(), chain);
    MockHttpServletResponse blocked = new MockHttpServletResponse();
    filter.doFilter(request("POST", "/api/auth/password/forgot"), blocked, chain);

    assertThat(blocked.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
    assertThat(blocked.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    var body = JsonMapper.builder().build().readTree(blocked.getContentAsString());
    assertThat(body.get("status").asInt()).isEqualTo(429);
    assertThat(body.get("code").asString()).isEqualTo("request.rate_limited");
    assertThat(body.get("detail").asString())
        .isEqualTo("Muitas tentativas. Tente novamente em instantes.");
    assertThat(body.get("instance").asString()).isEqualTo("/api/auth/password/forgot");
  }

  @Test
  void keysByRemoteAddressIgnoringForwardingHeaders() throws Exception {
    RateLimiter limiter =
        new RateLimiter(new InMemoryCounterStore(Clock.systemUTC()), "auth", true, 2, 60);
    RateLimitingFilter filter =
        new RateLimitingFilter(limiter, mock(ApiProblemResponseWriter.class));
    FilterChain chain = mock(FilterChain.class);

    filter.doFilter(spoofedRequest("203.0.113.1", null), new MockHttpServletResponse(), chain);
    filter.doFilter(spoofedRequest("198.51.100.7", null), new MockHttpServletResponse(), chain);
    MockHttpServletResponse blocked = new MockHttpServletResponse();
    filter.doFilter(spoofedRequest(null, "192.0.2.9"), blocked, chain);

    assertThat(blocked.getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS.value());
    verify(chain, org.mockito.Mockito.times(2))
        .doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
  }

  private static MockHttpServletRequest spoofedRequest(String forwardedFor, String connectingIp) {
    MockHttpServletRequest request = passwordGrantRequest();
    if (forwardedFor != null) {
      request.addHeader("X-Forwarded-For", forwardedFor);
    }
    if (connectingIp != null) {
      request.addHeader("CF-Connecting-IP", connectingIp);
    }
    return request;
  }

  private static MockHttpServletRequest request(String method, String uri) {
    MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
    request.setRequestURI(uri);
    request.setRemoteAddr("127.0.0.1");
    return request;
  }

  private static MockHttpServletRequest passwordGrantRequest() {
    MockHttpServletRequest request = request("POST", "/oauth2/token");
    request.addParameter("grant_type", "urn:vanep:params:oauth:grant-type:password");
    return request;
  }
}
