package br.com.vanep.auth.oauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import br.com.vanep.user.enums.AuthProvider;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;

@ExtendWith(MockitoExtension.class)
class VanepOidcUserServiceTest {

  @Mock private OAuthAccountService accounts;

  private static OidcUser incomingOidcUser(String subject, String email, String name) {
    OidcIdToken idToken =
        new OidcIdToken(
            "id-tok",
            Instant.now(),
            Instant.now().plusSeconds(300),
            Map.of(
                "sub",
                subject,
                "email",
                email,
                "email_verified",
                true,
                "name",
                name,
                "uid",
                "provider-uid-ignored"));
    OidcUserInfo userInfo =
        new OidcUserInfo(
            Map.of(
                "sub",
                subject,
                "email",
                email,
                "email_verified",
                true,
                "name",
                name,
                "uid",
                "provider-uid-ignored"));
    return new DefaultOidcUser(
        List.of(new SimpleGrantedAuthority("OIDC_USER")), idToken, userInfo, "email");
  }

  @Test
  void registeredUserGetsUidClaimAndRoleAuthority() {
    UserModel user = new UserModel();
    user.setEmail("current@vanep.com");
    user.setToken("usr-tok-99");
    user.setType(UserType.ADMIN);
    when(accounts.resolve(AuthProvider.GOOGLE, "g-sub", "google@vanep.com", true, "Admin"))
        .thenReturn(OAuthResolution.registered(user));

    OidcUser resolved =
        new VanepOidcUserService(accounts)
            .resolveUser(
                AuthProvider.GOOGLE, incomingOidcUser("g-sub", "google@vanep.com", "Admin"));

    assertThat(resolved.getUserInfo()).isNotNull();
    assertThat(resolved.getUserInfo().getClaimAsString("uid")).isEqualTo("usr-tok-99");
    assertThat(resolved.getAuthorities())
        .extracting(authority -> authority.getAuthority())
        .containsExactly("ROLE_ADMIN");
  }

  @Test
  void unregisteredUserHasPreRegisterRoleAndNoUidClaim() {
    when(accounts.resolve(AuthProvider.GOOGLE, "g-sub", "new@vanep.com", true, "New User"))
        .thenReturn(
            OAuthResolution.pending(AuthProvider.GOOGLE, "g-sub", "new@vanep.com", "New User"));

    OidcUser resolved =
        new VanepOidcUserService(accounts)
            .resolveUser(
                AuthProvider.GOOGLE, incomingOidcUser("g-sub", "new@vanep.com", "New User"));

    assertThat(resolved.getUserInfo()).isNotNull();
    assertThat(resolved.getUserInfo().getClaimAsString("uid")).isNull();
    assertThat(resolved.getAuthorities())
        .extracting(authority -> authority.getAuthority())
        .containsExactly(VanepOidcUserService.ROLE_PRE_REGISTER);
  }
}
