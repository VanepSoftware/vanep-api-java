package br.com.vanep.signature.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.vanep.shared.error.ApiProblemException;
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
  void startsWithNothingSetAndKeepsTheFlagOff() {
    assertFlagStaysOff(local);
    assertFlagStaysOff(prod);
  }

  @Test
  void prodNeverStartsWithTheSandboxOn() {
    prod.withPropertyValues("AUTENTIQUE_SANDBOX=true")
        .run(
            context ->
                assertThat(context)
                    .getFailure()
                    .rootCause()
                    .hasMessageContaining("AUTENTIQUE_SANDBOX"));
  }

  @Test
  void onlyProdNeedsTheWebhookSecretsToTurnTheFlagOn() {
    String token = "AUTENTIQUE_API_TOKEN=test-token";

    assertFlagCanBeTurnedOn(local.withPropertyValues(token));
    assertFlagStaysOff(prod.withPropertyValues(token));
    assertFlagCanBeTurnedOn(
        prod.withPropertyValues(token, "AUTENTIQUE_WEBHOOK_SECRETS=test-secret"));
  }

  private void assertFlagCanBeTurnedOn(ApplicationContextRunner runner) {
    runner.run(
        context ->
            assertThatCode(() -> context.getBean(AutentiqueConfigGuard.class).ensureCanBeEnabled())
                .doesNotThrowAnyException());
  }

  private void assertFlagStaysOff(ApplicationContextRunner runner) {
    runner.run(
        context ->
            assertThatThrownBy(
                    () -> context.getBean(AutentiqueConfigGuard.class).ensureCanBeEnabled())
                .isInstanceOfSatisfying(
                    ApiProblemException.class,
                    problem ->
                        assertThat(problem.getCode())
                            .isEqualTo("contract.signature.not_configured")));
  }
}
