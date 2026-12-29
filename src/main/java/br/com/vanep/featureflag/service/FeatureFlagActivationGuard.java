package br.com.vanep.featureflag.service;

import br.com.vanep.featureflag.enums.FeatureFlag;

public interface FeatureFlagActivationGuard {

  FeatureFlag flag();

  void ensureCanBeEnabled();
}
