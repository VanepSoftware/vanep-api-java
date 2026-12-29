package br.com.vanep.featureflag.service;

import org.togglz.core.Feature;

public interface FeatureFlagActivationGuard {

  Feature flag();

  void ensureCanBeEnabled();
}
