package br.com.vanep.auth.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.auth.security.OAuth2AuthorizationJackson;
import br.com.vanep.auth.security.VanepUserDetails;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.security.core.Authentication;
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
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.client.InMemoryRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;

class UserSessionRevokerTest {

  private static final String OWNER_TOKEN = "owner-token";
  private static final String CURRENT = "current-access";

  private final RegisteredClient client =
      RegisteredClient.withId("client-1")
          .clientId("vanep-mobile")
          .clientAuthenticationMethod(ClientAuthenticationMethod.NONE)
          .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
          .build();

  private EmbeddedDatabase database;
  private JdbcOAuth2AuthorizationService store;
  private UserSessionRevoker revoker;

  @BeforeEach
  void setUp() {
    database =
        new EmbeddedDatabaseBuilder()
            .generateUniqueName(true)
            .setType(EmbeddedDatabaseType.H2)
            .addScript("db/oauth2-authorization.sql")
            .build();
    JdbcTemplate jdbc = new JdbcTemplate(database);
    InMemoryRegisteredClientRepository clients = new InMemoryRegisteredClientRepository(client);
    store = new JdbcOAuth2AuthorizationService(jdbc, clients);
    OAuth2AuthorizationJackson.install(store, clients);
    revoker = new UserSessionRevoker(jdbc);
    saveSession("current", CURRENT, passwordLogin(OWNER_TOKEN, "owner@vanep.com"));
  }

  @AfterEach
  void tearDown() {
    database.shutdown();
  }

  @Test
  void endsTheOtherSessionsAndKeepsTheCurrentOne() {
    saveSession("other", "other-access", passwordLogin(OWNER_TOKEN, "owner@vanep.com"));

    revoker.revokeOthers(OWNER_TOKEN, CURRENT);

    assertThat(store.findById("other")).isNull();
    assertThat(store.findById("current")).isNotNull();
  }

  @Test
  void endsSessionsOpenedWithAPreviousEmail() {
    saveSession("old-email", "old-access", passwordLogin(OWNER_TOKEN, "before@vanep.com"));

    revoker.revokeOthers(OWNER_TOKEN, CURRENT);

    assertThat(store.findById("old-email")).isNull();
  }

  @Test
  void endsGoogleSessions() {
    saveSession("google", "google-access", googleLogin(OWNER_TOKEN, "owner@vanep.com"));

    revoker.revokeOthers(OWNER_TOKEN, CURRENT);

    assertThat(store.findById("google")).isNull();
  }

  @Test
  void endsAnAuthorizationCodeNotYetExchanged() {
    Instant now = Instant.now();
    store.save(
        authorization("pending", passwordLogin(OWNER_TOKEN, "owner@vanep.com"))
            .token(new OAuth2AuthorizationCode("code", now, now.plusSeconds(300)))
            .build());

    revoker.revokeOthers(OWNER_TOKEN, CURRENT);

    assertThat(store.findById("pending")).isNull();
  }

  @Test
  void keepsTheSessionsOfSomeoneElseWithAReusedEmail() {
    saveSession("stranger", "stranger-access", passwordLogin("stranger-uid", "owner@vanep.com"));

    revoker.revokeOthers(OWNER_TOKEN, CURRENT);

    assertThat(store.findById("stranger")).isNotNull();
  }

  private void saveSession(String id, String accessToken, Authentication principal) {
    Instant now = Instant.now();
    store.save(
        authorization(id, principal)
            .accessToken(
                new OAuth2AccessToken(
                    OAuth2AccessToken.TokenType.BEARER,
                    accessToken,
                    now,
                    now.plusSeconds(900),
                    Set.of("read")))
            .refreshToken(new OAuth2RefreshToken("refresh-" + id, now, now.plusSeconds(3600)))
            .build());
  }

  private OAuth2Authorization.Builder authorization(String id, Authentication principal) {
    return OAuth2Authorization.withRegisteredClient(client)
        .id(id)
        .principalName(principal.getName())
        .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
        .attribute(Principal.class.getName(), principal);
  }

  private static Authentication passwordLogin(String userToken, String email) {
    UserModel user = new UserModel();
    user.setType(UserType.CLIENT);
    user.setEmail(email);
    user.setToken(userToken);
    user.setVerified(true);
    return VanepUserDetails.authenticatedFor(user);
  }

  private static Authentication googleLogin(String userToken, String email) {
    Instant now = Instant.now();
    OidcIdToken idToken =
        new OidcIdToken(
            "id-token", now, now.plusSeconds(300), Map.of("sub", "google-sub", "email", email));
    OidcUserInfo userInfo =
        new OidcUserInfo(Map.of("sub", "google-sub", "email", email, "uid", userToken));
    DefaultOidcUser user =
        new DefaultOidcUser(
            List.of(new SimpleGrantedAuthority("ROLE_CLIENT")), idToken, userInfo, "email");
    return new OAuth2AuthenticationToken(user, user.getAuthorities(), "google");
  }
}
