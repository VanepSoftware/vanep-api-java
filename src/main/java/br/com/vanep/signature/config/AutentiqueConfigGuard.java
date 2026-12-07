package br.com.vanep.signature.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

@Component
public class AutentiqueConfigGuard {

  public AutentiqueConfigGuard(
      Environment environment,
      @Value("${vanep.signature.enabled}") boolean enabled,
      @Value("${vanep.signature.autentique.sandbox}") boolean sandbox,
      @Value("${vanep.signature.autentique.api-token}") String apiToken,
      @Value("${vanep.signature.autentique.webhook-secrets}") String webhookSecrets) {
    boolean production = environment.acceptsProfiles(Profiles.of("prod"));
    if (production && sandbox) {
      throw new IllegalStateException(
          "AUTENTIQUE_SANDBOX must be false in production: sandbox signatures have no legal value.");
    }
    if (enabled && apiToken.isBlank()) {
      throw new IllegalStateException(
          "Configure AUTENTIQUE_API_TOKEN or turn VANEP_SIGNATURE_ENABLED off.");
    }
    if (enabled && production && webhookSecrets.isBlank()) {
      throw new IllegalStateException(
          "Configure AUTENTIQUE_WEBHOOK_SECRETS: production only accepts signed webhooks.");
    }
  }
}
