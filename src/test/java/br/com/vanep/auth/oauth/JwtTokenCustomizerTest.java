package br.com.vanep.auth.oauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import br.com.vanep.assistant.enums.AssistantStatus;
import br.com.vanep.assistant.model.AssistantModel;
import br.com.vanep.assistant.repository.AssistantRepository;
import br.com.vanep.auth.security.VanepUserDetails;
import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.role.model.RoleModel;
import br.com.vanep.role.repository.RoleRepository;
import br.com.vanep.rolepermission.model.RolePermissionModel;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;

@ExtendWith(MockitoExtension.class)
class JwtTokenCustomizerTest {

  @Mock private UserRepository users;
  @Mock private DriverRepository drivers;
  @Mock private AssistantRepository assistants;
  @Mock private RoleRepository roles;

  private final PrincipalUserTokenResolver resolver = new PrincipalUserTokenResolver();

  private JwtTokenCustomizer customizer() {
    return new JwtTokenCustomizer(users, drivers, assistants, roles, resolver);
  }

  private static JwtEncodingContext context(OAuth2TokenType type, Authentication authentication) {
    return JwtEncodingContext.with(
            JwsHeader.with(SignatureAlgorithm.RS256),
            JwtClaimsSet.builder().subject(authentication.getName()))
        .principal(authentication)
        .tokenType(type)
        .build();
  }

  private static Authentication passwordPrincipal(String email, String userToken, UserType type) {
    VanepUserDetails details =
        new VanepUserDetails(
            email,
            "hash",
            userToken,
            true,
            true,
            List.of(new SimpleGrantedAuthority("ROLE_" + type.name())));
    return UsernamePasswordAuthenticationToken.authenticated(
        details, null, details.getAuthorities());
  }

  private static Authentication oidcPrincipal(String email, String userToken, UserType type) {
    OidcIdToken idToken =
        new OidcIdToken(
            "id-tok",
            Instant.now(),
            Instant.now().plusSeconds(300),
            Map.of("sub", "google-sub", "email", email));
    OidcUserInfo userInfo =
        new OidcUserInfo(Map.of("sub", "google-sub", "email", email, "uid", userToken));
    DefaultOidcUser oidcUser =
        new DefaultOidcUser(
            List.of(new SimpleGrantedAuthority("ROLE_" + type.name())), idToken, userInfo, "email");
    return UsernamePasswordAuthenticationToken.authenticated(
        oidcUser, null, oidcUser.getAuthorities());
  }

  @Test
  void addsRoleAndIdentityClaimsForClient() {
    UserModel user = new UserModel();
    user.setId(1L);
    user.setType(UserType.CLIENT);
    user.setEmail("new@vanep.com");
    user.setToken("tok-1");
    when(users.findByToken("tok-1")).thenReturn(Optional.of(user));

    JwtEncodingContext ctx =
        context(
            OAuth2TokenType.ACCESS_TOKEN,
            passwordPrincipal("old@vanep.com", "tok-1", UserType.CLIENT));
    customizer().customize(ctx);
    JwtClaimsSet claims = ctx.getClaims().build();

    String userType = claims.getClaim("user_type");
    String uid = claims.getClaim("uid");
    List<String> roleClaims = claims.getClaim("roles");
    assertThat(userType).isEqualTo("CLIENT");
    assertThat(uid).isEqualTo("tok-1");
    assertThat(roleClaims).containsExactly("ROLE_CLIENT");
    verify(users, never()).findByEmail(anyString());
  }

  @Test
  void resolvesClaimsFromPasswordlessVanepUserDetails() {
    UserModel user = new UserModel();
    user.setId(1L);
    user.setType(UserType.CLIENT);
    user.setEmail("a@vanep.com");
    user.setToken("tok-google");
    user.setVerified(true);
    when(users.findByToken("tok-google")).thenReturn(Optional.of(user));

    JwtEncodingContext ctx =
        context(OAuth2TokenType.ACCESS_TOKEN, VanepUserDetails.authenticatedFor(user));
    customizer().customize(ctx);

    assertThat((String) ctx.getClaims().build().getClaim("uid")).isEqualTo("tok-google");
    verify(users, never()).findByEmail(anyString());
  }

  @Test
  void resolvesClaimsFromOidcUserPrincipal() {
    UserModel user = new UserModel();
    user.setId(5L);
    user.setType(UserType.ADMIN);
    user.setEmail("new-admin@vanep.com");
    user.setToken("tok-oidc");
    when(users.findByToken("tok-oidc")).thenReturn(Optional.of(user));

    JwtEncodingContext ctx =
        context(
            OAuth2TokenType.ACCESS_TOKEN,
            oidcPrincipal("old-admin@vanep.com", "tok-oidc", UserType.ADMIN));
    customizer().customize(ctx);

    JwtClaimsSet claims = ctx.getClaims().build();
    assertThat((String) claims.getClaim("uid")).isEqualTo("tok-oidc");
    assertThat((String) claims.getClaim("user_type")).isEqualTo("ADMIN");
    verify(users, never()).findByEmail(anyString());
  }

  @Test
  void addsDriverStatusForDriver() {
    UserModel user = new UserModel();
    user.setId(2L);
    user.setType(UserType.DRIVER);
    user.setEmail("d@vanep.com");
    user.setToken("tok-2");
    DriverModel driver = new DriverModel();
    driver.setApprovalStatus(DriverApprovalStatus.APPROVED);
    when(users.findByToken("tok-2")).thenReturn(Optional.of(user));
    when(drivers.findByUserId(2L)).thenReturn(Optional.of(driver));

    JwtEncodingContext ctx =
        context(
            OAuth2TokenType.ACCESS_TOKEN,
            passwordPrincipal("d@vanep.com", "tok-2", UserType.DRIVER));
    customizer().customize(ctx);

    String status = ctx.getClaims().build().getClaim("driver_status");
    assertThat(status).isEqualTo("APPROVED");
  }

  @Test
  void addsAssistantStatusForAssistant() {
    UserModel user = new UserModel();
    user.setId(3L);
    user.setType(UserType.ASSISTANT);
    user.setEmail("a@vanep.com");
    user.setToken("tok-3");
    AssistantModel assistant = new AssistantModel();
    assistant.setStatus(AssistantStatus.UNLINKED);
    when(users.findByToken("tok-3")).thenReturn(Optional.of(user));
    when(assistants.findByUserId(3L)).thenReturn(Optional.of(assistant));

    JwtEncodingContext ctx =
        context(
            OAuth2TokenType.ACCESS_TOKEN,
            passwordPrincipal("a@vanep.com", "tok-3", UserType.ASSISTANT));
    customizer().customize(ctx);

    String status = ctx.getClaims().build().getClaim("assistant_status");
    assertThat(status).isEqualTo("UNLINKED");
  }

  @Test
  void omitsAssistantStatusForClient() {
    UserModel user = new UserModel();
    user.setId(1L);
    user.setType(UserType.CLIENT);
    user.setEmail("a@vanep.com");
    user.setToken("tok-1");
    when(users.findByToken("tok-1")).thenReturn(Optional.of(user));

    JwtEncodingContext ctx =
        context(
            OAuth2TokenType.ACCESS_TOKEN,
            passwordPrincipal("a@vanep.com", "tok-1", UserType.CLIENT));
    customizer().customize(ctx);

    Object status = ctx.getClaims().build().getClaim("assistant_status");
    assertThat(status).isNull();
  }

  @Test
  void addsPermissionsClaimFromUsersRoleBundle() {
    UserModel user = new UserModel();
    user.setId(1L);
    user.setRoleId(10L);
    user.setType(UserType.CLIENT);
    user.setEmail("a@vanep.com");
    user.setToken("tok-1");
    RolePermissionModel bundle = new RolePermissionModel();
    bundle.setPermissions(List.of("list_roles", "delete_role"));
    RoleModel role = new RoleModel();
    role.setRolePermission(bundle);
    when(users.findByToken("tok-1")).thenReturn(Optional.of(user));
    when(roles.findById(10L)).thenReturn(Optional.of(role));

    JwtEncodingContext ctx =
        context(
            OAuth2TokenType.ACCESS_TOKEN,
            passwordPrincipal("a@vanep.com", "tok-1", UserType.CLIENT));
    customizer().customize(ctx);

    List<String> permissions = ctx.getClaims().build().getClaim("permissions");
    assertThat(permissions).containsExactly("list_roles", "delete_role");
  }

  @Test
  void permissionsClaimIsEmptyWhenUserHasNoRole() {
    UserModel user = new UserModel();
    user.setId(1L);
    user.setType(UserType.CLIENT);
    user.setEmail("a@vanep.com");
    user.setToken("tok-1");
    when(users.findByToken("tok-1")).thenReturn(Optional.of(user));

    JwtEncodingContext ctx =
        context(
            OAuth2TokenType.ACCESS_TOKEN,
            passwordPrincipal("a@vanep.com", "tok-1", UserType.CLIENT));
    customizer().customize(ctx);

    List<String> permissions = ctx.getClaims().build().getClaim("permissions");
    assertThat(permissions).isEmpty();
  }

  @Test
  void skipsNonAccessTokens() {
    JwtEncodingContext ctx =
        context(OAuth2TokenType.REFRESH_TOKEN, new TestingAuthenticationToken("a@vanep.com", null));
    customizer().customize(ctx);
    Object userType = ctx.getClaims().build().getClaim("user_type");
    assertThat(userType).isNull();
  }

  @Test
  void refusesUnknownUserToken() {
    when(users.findByToken("tok-missing")).thenReturn(Optional.empty());
    JwtEncodingContext ctx =
        context(
            OAuth2TokenType.ACCESS_TOKEN,
            passwordPrincipal("x@vanep.com", "tok-missing", UserType.CLIENT));

    assertThatThrownBy(() -> customizer().customize(ctx))
        .isInstanceOf(OAuth2AuthenticationException.class)
        .extracting(ex -> ((OAuth2AuthenticationException) ex).getError().getErrorCode())
        .isEqualTo(OAuth2ErrorCodes.INVALID_GRANT);
  }

  @Test
  void refusesPrincipalWithoutUserToken() {
    JwtEncodingContext ctx =
        context(OAuth2TokenType.ACCESS_TOKEN, new TestingAuthenticationToken("x@vanep.com", null));

    assertThatThrownBy(() -> customizer().customize(ctx))
        .isInstanceOf(OAuth2AuthenticationException.class)
        .extracting(ex -> ((OAuth2AuthenticationException) ex).getError().getErrorCode())
        .isEqualTo(OAuth2ErrorCodes.INVALID_GRANT);
    verify(users, never()).findByEmail(anyString());
  }
}
