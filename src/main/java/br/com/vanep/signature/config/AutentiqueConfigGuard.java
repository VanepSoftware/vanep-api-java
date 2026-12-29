package br.com.vanep.signature.config;

import br.com.vanep.featureflag.enums.FeatureFlag;
import br.com.vanep.featureflag.service.FeatureFlagActivationGuard;
import br.com.vanep.shared.error.ApiProblemException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;
import org.togglz.core.Feature;

@Component
public class AutentiqueConfigGuard implements FeatureFlagActivationGuard {

  private final boolean configured;

  public AutentiqueConfigGuard(
      Environment environment,
      @Value("${vanep.signature.autentique.sandbox}") boolean sandbox,
      @Value("${vanep.signature.autentique.api-token}") String apiToken,
      @Value("${vanep.signature.autentique.webhook-secrets}") String webhookSecrets) {
    boolean production = environment.acceptsProfiles(Profiles.of("prod"));
    if (production && sandbox) {
      throw new IllegalStateException(
          "AUTENTIQUE_SANDBOX must be false in production: sandbox signatures have no legal value.");
    }
    // Production only accepts signed webhooks.
    this.configured = !apiToken.isBlank() && !(production && webhookSecrets.isBlank());
  }

  @Override
  public Feature flag() {
    return FeatureFlag.CONTRACT_SIGNATURE;
  }

  @Override
  public void ensureCanBeEnabled() {
    if (!configured) {
      throw ApiProblemException.conflict("contract.signature.not_configured");
    }
  }
}
