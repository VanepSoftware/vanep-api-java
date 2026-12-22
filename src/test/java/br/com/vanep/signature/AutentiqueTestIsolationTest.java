package br.com.vanep.signature;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class AutentiqueTestIsolationTest {
  @Value("${vanep.signature.autentique.api-url}")
  private String apiUrl;

  @Value("${vanep.signature.autentique.api-token}")
  private String apiToken;

  @Test
  void testProfileNeverReachesAutentique() {
    assertThat(URI.create(apiUrl).getHost())
        .as("test profile api-url must be unreachable (rule 50)")
        .isIn("localhost", "127.0.0.1", "::1");
    assertThat(apiToken).as("test profile token must be obviously fake (rule 50)").contains("test");
  }
}
