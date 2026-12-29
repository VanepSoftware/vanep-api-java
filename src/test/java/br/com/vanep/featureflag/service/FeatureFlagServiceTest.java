package br.com.vanep.featureflag.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.vanep.featureflag.dto.FeatureFlagSettingRequestDTO;
import br.com.vanep.featureflag.enums.FeatureFlag;
import br.com.vanep.featureflag.enums.SampleFeatureFlag;
import br.com.vanep.featureflag.mapper.FeatureFlagMapper;
import br.com.vanep.shared.error.ApiProblemException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.togglz.core.Feature;
import org.togglz.core.manager.EnumBasedFeatureProvider;
import org.togglz.core.manager.FeatureManager;
import org.togglz.core.manager.FeatureManagerBuilder;
import org.togglz.core.repository.FeatureState;
import org.togglz.core.repository.mem.InMemoryStateRepository;
import org.togglz.core.user.NoOpUserProvider;
import org.togglz.core.user.SimpleFeatureUser;

class FeatureFlagServiceTest {

  private final FeatureManager manager = buildManager(SampleFeatureFlag.class);
  private final FeatureFlagService service =
      new FeatureFlagService(manager, new FeatureFlagMapper(), List.of());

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
        new FeatureFlagService(buildManager(FeatureFlag.class), new FeatureFlagMapper(), List.of());

    assertThat(production.findForCaller().flags()).hasSize(FeatureFlag.values().length);
    assertThat(production.findSettings()).hasSize(FeatureFlag.values().length);
  }

  @Test
  void aUserListIsResolvedForTheGivenUserAndNotForTheCaller() {
    service.updateSetting(
        "NEW_CHECKLIST",
        new FeatureFlagSettingRequestDTO(true, null, List.of("driver-uid")),
        "admin-uid");

    assertThat(service.isEnabled(SampleFeatureFlag.NEW_CHECKLIST)).isFalse();
    assertThat(service.isEnabledFor(SampleFeatureFlag.NEW_CHECKLIST, "driver-uid")).isTrue();
    assertThat(service.isEnabledFor(SampleFeatureFlag.NEW_CHECKLIST, "client-uid")).isFalse();
  }

  @Test
  void aFlagWithoutARuleIsResolvedForAnyUser() {
    assertThat(service.isEnabledFor(SampleFeatureFlag.NEW_CHECKLIST, "driver-uid")).isFalse();

    service.updateSetting(
        "NEW_CHECKLIST", new FeatureFlagSettingRequestDTO(true, null, null), "admin-uid");

    assertThat(service.isEnabledFor(SampleFeatureFlag.NEW_CHECKLIST, "driver-uid")).isTrue();
  }

  @Test
  void aFlagTurnedOffIsOffEvenForAUserInItsList() {
    service.updateSetting(
        "NEW_CHECKLIST",
        new FeatureFlagSettingRequestDTO(false, null, List.of("driver-uid")),
        "admin-uid");

    assertThat(service.isEnabledFor(SampleFeatureFlag.NEW_CHECKLIST, "driver-uid")).isFalse();
  }

  // Whoever is signed in gets the same answer as when someone else asks about them.
  @Test
  void aPercentageGivesTheSameAnswerAsForTheSignedInUser() {
    for (int index = 0; index < 50; index++) {
      String uid = "uid-" + index;
      FeatureFlagService signedIn =
          new FeatureFlagService(
              new FeatureManagerBuilder()
                  .featureProvider(
                      new EnumBasedFeatureProvider().addFeatureEnum(SampleFeatureFlag.class))
                  .stateRepository(new InMemoryStateRepository())
                  .userProvider(() -> new SimpleFeatureUser(uid, false))
                  .build(),
              new FeatureFlagMapper(),
              List.of());
      signedIn.updateSetting(
          "SHARED_ROUTE", new FeatureFlagSettingRequestDTO(true, 50, null), "admin-uid");

      assertThat(signedIn.isEnabledFor(SampleFeatureFlag.SHARED_ROUTE, uid))
          .isEqualTo(signedIn.isEnabled(SampleFeatureFlag.SHARED_ROUTE));
    }
  }

  @Test
  void aGuardBlocksOnlyTurningItsOwnFlagOn() {
    FeatureFlagService guarded =
        new FeatureFlagService(manager, new FeatureFlagMapper(), List.of(new ClosedGuard()));
    FeatureFlagSettingRequestDTO on = new FeatureFlagSettingRequestDTO(true, null, null);
    FeatureFlagSettingRequestDTO off = new FeatureFlagSettingRequestDTO(false, null, null);

    assertThatThrownBy(() -> guarded.updateSetting("NEW_CHECKLIST", on, "admin-uid"))
        .isInstanceOf(ApiProblemException.class);
    assertThat(guarded.isEnabled(SampleFeatureFlag.NEW_CHECKLIST)).isFalse();
    assertThatCode(() -> guarded.updateSetting("NEW_CHECKLIST", off, "admin-uid"))
        .doesNotThrowAnyException();
    assertThat(guarded.updateSetting("SHARED_ROUTE", on, "admin-uid").enabled()).isTrue();
  }

  private static class ClosedGuard implements FeatureFlagActivationGuard {
    @Override
    public Feature flag() {
      return SampleFeatureFlag.NEW_CHECKLIST;
    }

    @Override
    public void ensureCanBeEnabled() {
      throw ApiProblemException.conflict("contract.signature.not_configured");
    }
  }
}
