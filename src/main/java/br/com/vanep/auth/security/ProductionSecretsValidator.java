package br.com.vanep.auth.security;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile({"prod", "staging"})
public class ProductionSecretsValidator implements InitializingBean {

  private static final String DEFAULT_REMEMBER_ME_KEY = "vanep-remember-me-change-me";
  private static final String DEFAULT_PEPPER = "dev-pepper-please-change";
  private static final String DEFAULT_CHAT_ENCRYPTION_KEY = "0".repeat(64);

  private final String rememberMeKey;
  private final String pepper;
  private final String jwkPrivateKey;
  private final String jwkPublicKey;
  private final String oauthClientSecret;
  private final String chatEncryptionKey;

  public ProductionSecretsValidator(
      @Value("${vanep.remember-me.key:}") String rememberMeKey,
      @Value("${vanep.password.pepper:}") String pepper,
      @Value("${vanep.oauth.jwk.private-key:}") String jwkPrivateKey,
      @Value("${vanep.oauth.jwk.public-key:}") String jwkPublicKey,
      @Value("${vanep.oauth.client.secret:}") String oauthClientSecret,
      @Value("${vanep.chat.encryption-key:}") String chatEncryptionKey) {
    this.rememberMeKey = rememberMeKey;
    this.pepper = pepper;
    this.jwkPrivateKey = jwkPrivateKey;
    this.jwkPublicKey = jwkPublicKey;
    this.oauthClientSecret = oauthClientSecret;
    this.chatEncryptionKey = chatEncryptionKey;
  }

  @Override
  public void afterPropertiesSet() {
    requireSecret("vanep.remember-me.key", rememberMeKey, DEFAULT_REMEMBER_ME_KEY);
    requireSecret("vanep.password.pepper", pepper, DEFAULT_PEPPER);
    requireSecret("vanep.chat.encryption-key", chatEncryptionKey, DEFAULT_CHAT_ENCRYPTION_KEY);
    // With only one half of the pair the server silently signs with the dev key.
    if (jwkPrivateKey == null
        || jwkPrivateKey.isBlank()
        || jwkPublicKey == null
        || jwkPublicKey.isBlank()) {
      throw new IllegalStateException(
          "Em staging e produção configure vanep.oauth.jwk.private-key e"
              + " vanep.oauth.jwk.public-key (par RSA estável).");
    }
    if (oauthClientSecret == null || oauthClientSecret.isBlank()) {
      throw new IllegalStateException(
          "Em produção configure vanep.oauth.client.secret (segredo do cliente web).");
    }
  }

  private static void requireSecret(String name, String value, String insecureDefault) {
    if (value == null || value.isBlank() || value.equals(insecureDefault)) {
      throw new IllegalStateException(
          "Em produção configure um valor seguro para " + name + " (não pode ficar no default).");
    }
  }
}
