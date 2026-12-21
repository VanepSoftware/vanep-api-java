package br.com.vanep.auth.oauth;

import br.com.vanep.user.enums.AuthProvider;
import br.com.vanep.user.model.UserModel;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;

@Service
public class VanepOidcUserService extends OidcUserService {

  public static final String ROLE_PRE_REGISTER = "ROLE_PRE_REGISTER";

  private final OAuthAccountService accounts;

  public VanepOidcUserService(OAuthAccountService accounts) {
    this.accounts = accounts;
  }

  @Override
  public OidcUser loadUser(OidcUserRequest userRequest) throws OAuth2AuthenticationException {
    OidcUser oidcUser = super.loadUser(userRequest);
    AuthProvider provider = providerOf(userRequest.getClientRegistration().getRegistrationId());
    return resolveUser(provider, oidcUser);
  }

  OidcUser resolveUser(AuthProvider provider, OidcUser oidcUser) {
    // Spring's OidcIdTokenValidator already rejects ID tokens without "sub".
    String providerUid = Objects.requireNonNull(oidcUser.getSubject());
    String email = oidcUser.getEmail();
    boolean emailVerified = Boolean.TRUE.equals(oidcUser.getEmailVerified());
    String name = oidcUser.getFullName() != null ? oidcUser.getFullName() : email;

    OAuthResolution resolution =
        accounts.resolve(provider, providerUid, email, emailVerified, name);

    Map<String, Object> claims = new HashMap<>(oidcUser.getClaims());
    if (resolution.registered()) {
      UserModel user = Objects.requireNonNull(resolution.user());
      claims.put("email", user.getEmail());
      claims.put("uid", user.getToken());
      List<GrantedAuthority> authorities =
          List.of(new SimpleGrantedAuthority("ROLE_" + user.getType().name()));
      return new DefaultOidcUser(
          authorities, oidcUser.getIdToken(), new OidcUserInfo(claims), "email");
    }

    claims.put("email", email);
    claims.remove("uid");
    List<GrantedAuthority> authorities = List.of(new SimpleGrantedAuthority(ROLE_PRE_REGISTER));
    return new DefaultOidcUser(
        authorities, oidcUser.getIdToken(), new OidcUserInfo(claims), "email");
  }

  private static AuthProvider providerOf(String registrationId) {
    return switch (registrationId) {
      case "google" -> AuthProvider.GOOGLE;
      case "apple" -> AuthProvider.APPLE;
      default -> throw new IllegalStateException("Provedor OAuth desconhecido: " + registrationId);
    };
  }
}
