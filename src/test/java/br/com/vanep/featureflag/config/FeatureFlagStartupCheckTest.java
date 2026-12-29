package br.com.vanep.featureflag.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

import br.com.vanep.featureflag.service.FeatureFlagService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class FeatureFlagStartupCheckTest {

  private final FeatureFlagService featureFlags = mock();
  private final ApplicationContextRunner application =
      new ApplicationContextRunner()
          .withBean(FeatureFlagService.class, () -> featureFlags)
          .withUserConfiguration(FeatureFlagStartupCheck.class);

  @Test
  void theApplicationStartsWhenTheEnabledFlagsAreConfigured() {
    application.run(context -> assertThat(context).hasNotFailed());
  }

  @Test
  void theApplicationDoesNotStartWithAnEnabledFlagMissingItsConfiguration() {
    doThrow(new IllegalStateException("CONTRACT_SIGNATURE"))
        .when(featureFlags)
        .ensureEnabledFlagsAreConfigured();

    application.run(
        context -> assertThat(context).getFailure().hasMessageContaining("CONTRACT_SIGNATURE"));
  }
}
