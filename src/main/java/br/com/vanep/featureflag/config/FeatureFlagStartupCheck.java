package br.com.vanep.featureflag.config;

import br.com.vanep.featureflag.service.FeatureFlagService;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

@Component
public class FeatureFlagStartupCheck implements SmartInitializingSingleton {

  private final FeatureFlagService featureFlags;

  public FeatureFlagStartupCheck(FeatureFlagService featureFlags) {
    this.featureFlags = featureFlags;
  }

  @Override
  public void afterSingletonsInstantiated() {
    featureFlags.ensureEnabledFlagsAreConfigured();
  }
}
