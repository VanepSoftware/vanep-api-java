package br.com.vanep.signature.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

// Loads the real application*.properties, so the defaults of each profile are part of the test.
class AutentiqueConfigGuardTest {

  private final ApplicationContextRunner local =
      new ApplicationContextRunner()
          .withInitializer(new ConfigDataApplicationContextInitializer())
          .withUserConfiguration(AutentiqueConfigGuard.class);
  private final ApplicationContextRunner prod =
      local.withPropertyValues("spring.profiles.active=prod");

  @Test
  void signingOffStartsWithNothingSet() {
    assertStarts(local);
    assertStarts(prod);
  }

  @Test
  void prodNeverStartsWithTheSandboxOn() {
    assertFailsNaming(prod.withPropertyValues("AUTENTIQUE_SANDBOX=true"), "AUTENTIQUE_SANDBOX");
  }

  @Test
  void signingOnNeedsTheApiToken() {
    assertFailsNaming(
        local.withPropertyValues("VANEP_SIGNATURE_ENABLED=true", "AUTENTIQUE_API_TOKEN="),
        "AUTENTIQUE_API_TOKEN");
  }

  @Test
  void onlyProdNeedsTheWebhookSecrets() {
    String[] signingOn = {"VANEP_SIGNATURE_ENABLED=true", "AUTENTIQUE_API_TOKEN=test-token"};

    assertStarts(local.withPropertyValues(signingOn));
    assertFailsNaming(prod.withPropertyValues(signingOn), "AUTENTIQUE_WEBHOOK_SECRETS");
    assertStarts(
        prod.withPropertyValues(signingOn)
            .withPropertyValues("AUTENTIQUE_WEBHOOK_SECRETS=test-secret"));
  }

  private void assertStarts(ApplicationContextRunner runner) {
    runner.run(context -> assertThat(context).hasNotFailed());
  }

  private void assertFailsNaming(ApplicationContextRunner runner, String setting) {
    runner.run(
        context -> assertThat(context).getFailure().rootCause().hasMessageContaining(setting));
  }
}
