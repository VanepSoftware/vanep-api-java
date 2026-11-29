package br.com.vanep.auth.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;

// MockMvc with springSecurity() runs only the security chain, so only a real server shows
// whether the rate limit runs before Spring Security answers /oauth2/token and /login.
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"vanep.security.rate-limit.enabled=true", "vanep.security.rate-limit.capacity=2"})
@ActiveProfiles("test")
class RateLimitingFilterIntegrationTest {

  private final HttpClient http =
      HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

  @LocalServerPort private int port;

  @Test
  void limitsTheMobileTokenEndpoint() throws Exception {
    String body =
        "grant_type=urn:vanep:params:oauth:grant-type:password"
            + "&username=rate-limit%40vanep.com&password=wrong&client_id=vanep-mobile";

    assertThat(postFormThreeTimes("/oauth2/token", body)).containsExactly(400, 400, 429);
  }

  @Test
  void doesNotLimitTokenGrantsThatCannotGuessPasswords() throws Exception {
    String body = "grant_type=refresh_token&refresh_token=unknown&client_id=vanep-mobile";

    assertThat(postFormThreeTimes("/oauth2/token", body)).doesNotContain(429);
  }

  @Test
  void limitsTheWebLoginForm() throws Exception {
    String body = "username=rate-limit%40vanep.com&password=wrong";

    assertThat(postFormThreeTimes("/login", body).getLast()).isEqualTo(429);
  }

  private List<Integer> postFormThreeTimes(String path, String body)
      throws IOException, InterruptedException {
    List<Integer> statuses = new ArrayList<>();
    for (int attempt = 0; attempt < 3; attempt++) {
      HttpRequest request =
          HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
              .header("Content-Type", "application/x-www-form-urlencoded")
              .POST(HttpRequest.BodyPublishers.ofString(body))
              .build();
      statuses.add(http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode());
    }
    return statuses;
  }
}
