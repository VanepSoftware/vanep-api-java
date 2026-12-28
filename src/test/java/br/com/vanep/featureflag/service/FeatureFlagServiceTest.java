package br.com.vanep.featureflag.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.vanep.featureflag.enums.FeatureFlag;
import br.com.vanep.featureflag.enums.SampleFeatureFlag;
import br.com.vanep.featureflag.mapper.FeatureFlagMapper;
import br.com.vanep.shared.error.ApiProblemException;
import org.junit.jupiter.api.Test;
import org.togglz.core.Feature;
import org.togglz.core.manager.EnumBasedFeatureProvider;
import org.togglz.core.manager.FeatureManager;
import org.togglz.core.manager.FeatureManagerBuilder;
import org.togglz.core.repository.FeatureState;
import org.togglz.core.repository.mem.InMemoryStateRepository;
import org.togglz.core.user.NoOpUserProvider;

class FeatureFlagServiceTest {

  private final FeatureManager manager = buildManager(SampleFeatureFlag.class);
  private final FeatureFlagService service =
      new FeatureFlagService(manager, new FeatureFlagMapper());

  private static FeatureManager buildManager(Class<? extends Feature> flags) {
    return new FeatureManagerBuilder()
        .featureProvider(new EnumBasedFeatureProvider().addFeatureEnum(flags))
        .stateRepository(new InMemoryStateRepository())
        .userProvider(new NoOpUserProvider())
        .build();
  }

  @Test
  void requireEnabledRejectsAFlagThatWasNeverConfigured() {
    assertThatThrownBy(() -> service.requireEnabled(SampleFeatureFlag.NEW_CHECKLIST))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            problem -> {
              assertThat(problem.getCode()).isEqualTo("feature_flag.disabled");
              assertThat(problem.getStatusCode().value()).isEqualTo(404);
            });
  }

  @Test
  void requireEnabledAcceptsAnEnabledFlag() {
    manager.setFeatureState(new FeatureState(SampleFeatureFlag.NEW_CHECKLIST, true));

    assertThatCode(() -> service.requireEnabled(SampleFeatureFlag.NEW_CHECKLIST))
        .doesNotThrowAnyException();
  }

  @Test
  void theProductionFlagsCanBeListedEvenWhenThereAreNone() {
    FeatureFlagService production =
        new FeatureFlagService(buildManager(FeatureFlag.class), new FeatureFlagMapper());

    assertThat(production.findForCaller().flags()).hasSize(FeatureFlag.values().length);
    assertThat(production.findSettings()).hasSize(FeatureFlag.values().length);
  }
}
