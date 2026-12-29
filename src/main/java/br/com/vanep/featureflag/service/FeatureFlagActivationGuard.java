package br.com.vanep.featureflag.service;

import org.togglz.core.Feature;

// Implemented by a feature whose flag must stay off until the environment is configured for it.
public interface FeatureFlagActivationGuard {

  Feature flag();

  void ensureCanBeEnabled();
}
