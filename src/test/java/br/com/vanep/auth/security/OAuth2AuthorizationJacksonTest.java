package br.com.vanep.auth.security;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.InMemoryRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;

class OAuth2AuthorizationJacksonTest {

  private static final String REFRESH_TOKEN_VALUE = "refresh-value";

  private EmbeddedDatabase database;
  private RegisteredClient client;
  private JdbcOAuth2AuthorizationService store;

  @BeforeEach
  void setUp() {
    database =
        new EmbeddedDatabaseBuilder()
            .generateUniqueName(true)
            .setType(EmbeddedDatabaseType.H2)
            .addScript(
                "org/springframework/security/oauth2/server/authorization/oauth2-authorization-schema.sql")
            .build();
    client =
        RegisteredClient.withId("client-1")
            .clientId("vanep-frontend")
            .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
            .redirectUri("http://localhost:3000/callback")
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
            .build();
    InMemoryRegisteredClientRepository clients = new InMemoryRegisteredClientRepository(client);
    store = new JdbcOAuth2AuthorizationService(new JdbcTemplate(database), clients);
    OAuth2AuthorizationJackson.install(store, clients);
  }

  @AfterEach
  void tearDown() {
    database.shutdown();
  }

  @Test
  void jdbcStoreReadsTheFormLoginPrincipalBack() {
    VanepUserDetails user =
        new VanepUserDetails(
            "a@vanep.com",
            "bound$hash",
            "user-token-alpha",
            true,
            true,
            List.of(new SimpleGrantedAuthority("ROLE_CLIENT")));
    UsernamePasswordAuthenticationToken authentication =
        UsernamePasswordAuthenticationToken.authenticated(
            user, user.getPassword(), user.getAuthorities());
    Instant now = Instant.now();
    OAuth2AccessToken accessToken =
        new OAuth2AccessToken(
            OAuth2AccessToken.TokenType.BEARER,
            "access-value",
            now,
            now.plusSeconds(900),
            Set.of("read"));
    store.save(
        OAuth2Authorization.withRegisteredClient(client)
            .principalName(user.getUsername())
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .attribute(Principal.class.getName(), authentication)
            .token(accessToken)
            .refreshToken(new OAuth2RefreshToken(REFRESH_TOKEN_VALUE, now, now.plusSeconds(3600)))
            .build());

    OAuth2Authorization found =
        Objects.requireNonNull(
            store.findByToken(REFRESH_TOKEN_VALUE, OAuth2TokenType.REFRESH_TOKEN));
    UsernamePasswordAuthenticationToken stored = found.getAttribute(Principal.class.getName());
    VanepUserDetails principal = (VanepUserDetails) stored.getPrincipal();

    assertThat(principal.getUsername()).isEqualTo("a@vanep.com");
    assertThat(principal.getUserToken()).isEqualTo("user-token-alpha");
    assertThat(principal.getPassword()).isEqualTo("bound$hash");
    assertThat(principal.isEnabled()).isTrue();
    assertThat(principal.isAccountNonLocked()).isTrue();
    assertThat(principal.getAuthorities())
        .extracting(authority -> authority.getAuthority())
        .containsExactly("ROLE_CLIENT");
  }

  @Test
  void jdbcStoreReadsThePasswordlessAuthenticatedPrincipalBack() {
    UserModel user = new UserModel();
    user.setEmail("google@vanep.com");
    user.setToken("user-token-google");
    user.setType(UserType.DRIVER);
    user.setVerified(true);

    var authentication = VanepUserDetails.authenticatedFor(user);
    Instant now = Instant.now();
    OAuth2AccessToken accessToken =
        new OAuth2AccessToken(
            OAuth2AccessToken.TokenType.BEARER,
            "access-value",
            now,
            now.plusSeconds(900),
            Set.of("read"));
    store.save(
        OAuth2Authorization.withRegisteredClient(client)
            .principalName(authentication.getName())
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .attribute(Principal.class.getName(), authentication)
            .token(accessToken)
            .refreshToken(new OAuth2RefreshToken(REFRESH_TOKEN_VALUE, now, now.plusSeconds(3600)))
            .build());

    OAuth2Authorization found =
        Objects.requireNonNull(
            store.findByToken(REFRESH_TOKEN_VALUE, OAuth2TokenType.REFRESH_TOKEN));
    UsernamePasswordAuthenticationToken stored = found.getAttribute(Principal.class.getName());
    VanepUserDetails principal = (VanepUserDetails) stored.getPrincipal();

    assertThat(stored.isAuthenticated()).isTrue();
    assertThat(principal.getUsername()).isEqualTo("google@vanep.com");
    assertThat(principal.getUserToken()).isEqualTo("user-token-google");
    assertThat(principal.getPassword()).isNull();
    assertThat(principal.getAuthorities())
        .extracting(authority -> authority.getAuthority())
        .containsExactly("ROLE_DRIVER");
  }

  @Test
  void jdbcStoreReadsTheOidcLoginPrincipalBackWithUidClaim() {
    Instant now = Instant.now();
    OidcIdToken idToken =
        new OidcIdToken(
            "id-token-value",
            now,
            now.plusSeconds(300),
            Map.of("sub", "google-subject-9", "email", "admin@vanep.com"));
    OidcUserInfo userInfo =
        new OidcUserInfo(
            Map.of(
                "sub", "google-subject-9",
                "email", "admin@vanep.com",
                "uid", "user-token-oidc"));
    DefaultOidcUser oidcUser =
        new DefaultOidcUser(
            List.of(new SimpleGrantedAuthority("ROLE_ADMIN")), idToken, userInfo, "email");
    OAuth2AuthenticationToken authentication =
        new OAuth2AuthenticationToken(oidcUser, oidcUser.getAuthorities(), "google");

    OAuth2AccessToken accessToken =
        new OAuth2AccessToken(
            OAuth2AccessToken.TokenType.BEARER,
            "access-value",
            now,
            now.plusSeconds(900),
            Set.of("read"));
    store.save(
        OAuth2Authorization.withRegisteredClient(client)
            .principalName(authentication.getName())
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .attribute(Principal.class.getName(), authentication)
            .token(accessToken)
            .refreshToken(new OAuth2RefreshToken(REFRESH_TOKEN_VALUE, now, now.plusSeconds(3600)))
            .build());

    OAuth2Authorization found =
        Objects.requireNonNull(
            store.findByToken(REFRESH_TOKEN_VALUE, OAuth2TokenType.REFRESH_TOKEN));
    OAuth2AuthenticationToken stored = found.getAttribute(Principal.class.getName());
    DefaultOidcUser principal = (DefaultOidcUser) stored.getPrincipal();

    assertThat(principal.getName()).isEqualTo("admin@vanep.com");
    assertThat(principal.getUserInfo()).isNotNull();
    assertThat(principal.getUserInfo().getClaimAsString("uid")).isEqualTo("user-token-oidc");
    assertThat(principal.getAuthorities())
        .extracting(authority -> authority.getAuthority())
        .containsExactly("ROLE_ADMIN");
  }
}
