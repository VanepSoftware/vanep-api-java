package br.com.vanep.auth.oauth.grant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.auth.security.VanepUserDetails;
import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.Principal;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.util.UriComponentsBuilder;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class MobileTokenFlowTest {

  private static final String MOBILE_CLIENT_ID = "vanep-mobile";
  private static final String WEB_CLIENT_ID = "vanep-frontend";
  private static final String WEB_CLIENT_SECRET = "test-web-client-secret";
  private static final String MOBILE_REDIRECT_URI = "com.vanep.vanepmobile://oauth2redirect";
  private static final String WEB_REDIRECT_URI = "http://localhost:3000/api/auth/callback/vanep";
  private static final String CODE_VERIFIER = "vanep-mobile-code-verifier-with-enough-entropy";
  private static final String DRIVER_EMAIL = "mobile-driver@vanep.com";

  @Autowired private WebApplicationContext context;
  @Autowired private UserRepository users;
  @Autowired private DriverRepository drivers;
  @Autowired private PasswordEncoder passwordEncoder;
  @Autowired private JwtDecoder jwtDecoder;
  @Autowired private OAuth2AuthorizationService authorizations;
  @Autowired private RegisteredClientRepository registeredClients;

  private final ObjectMapper objectMapper = new ObjectMapper();
  private MockMvc mockMvc;
  private UserModel driverUser;

  @BeforeEach
  void setUp() {
    mockMvc =
        MockMvcBuilders.webAppContextSetup(context)
            .apply(SecurityMockMvcConfigurers.springSecurity())
            .build();
    driverUser = persistDriver();
  }

  @Test
  void mobileAuthorizationCodeNowReturnsARefreshToken() throws Exception {
    JsonNode tokens = exchangeAuthorizationCode(MOBILE_CLIENT_ID, MOBILE_REDIRECT_URI);

    assertThat(tokens.hasNonNull("access_token")).isTrue();
    assertThat(tokens.hasNonNull("refresh_token")).isTrue();
    assertThat(tokens.get("token_type").asText()).isEqualTo("Bearer");
  }

  @Test
  void webClientGetsARefreshToken() throws Exception {
    JsonNode tokens = exchangeAuthorizationCode(WEB_CLIENT_ID, WEB_REDIRECT_URI);

    assertThat(tokens.hasNonNull("access_token")).isTrue();
    assertThat(tokens.hasNonNull("refresh_token")).isTrue();
  }

  @Test
  void webClientRefreshesWithItsSecret() throws Exception {
    String refreshToken =
        exchangeAuthorizationCode(WEB_CLIENT_ID, WEB_REDIRECT_URI).get("refresh_token").asText();

    JsonNode refreshed = refreshAsWebClient(refreshToken, status().isOk());

    assertThat(refreshed.hasNonNull("access_token")).isTrue();
    assertThat(jwtDecoder.decode(refreshed.get("access_token").asText())).isNotNull();
  }

  /**
   * The web client authenticates with a secret, so {@link MobileClientAuthenticationConverter} must
   * not claim its refresh request and hand it to the mobile-only provider.
   */
  @Test
  void webClientRefreshWithoutItsSecretIsRejected() throws Exception {
    String refreshToken =
        exchangeAuthorizationCode(WEB_CLIENT_ID, WEB_REDIRECT_URI).get("refresh_token").asText();

    mockMvc
        .perform(
            post("/oauth2/token")
                .params(
                    form(
                        "grant_type",
                        "refresh_token",
                        "refresh_token",
                        refreshToken,
                        "client_id",
                        WEB_CLIENT_ID)))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error").value("invalid_client"));
  }

  /** Rotation stays off for the stateless Next.js BFF: it cannot persist a rotated token safely. */
  @Test
  void webClientKeepsTheSameRefreshTokenAcrossRefreshes() throws Exception {
    String refreshToken =
        exchangeAuthorizationCode(WEB_CLIENT_ID, WEB_REDIRECT_URI).get("refresh_token").asText();

    JsonNode refreshed = refreshAsWebClient(refreshToken, status().isOk());

    assertThat(refreshed.get("refresh_token").asText()).isEqualTo(refreshToken);
    assertThat(refreshAsWebClient(refreshToken, status().isOk()).hasNonNull("access_token"))
        .isTrue();
  }

  @Test
  void accessTokenKeepsItsVanepClaims() throws Exception {
    JsonNode tokens = exchangeAuthorizationCode(MOBILE_CLIENT_ID, MOBILE_REDIRECT_URI);

    var claims = jwtDecoder.decode(tokens.get("access_token").asText()).getClaims();

    UserModel driver = users.findByEmail(DRIVER_EMAIL).orElseThrow();
    assertThat(claims).containsEntry("uid", driver.getToken());
    assertThat(claims).containsEntry("user_type", "DRIVER");
    assertThat(claims).containsEntry("driver_status", DriverApprovalStatus.PENDING.name());
    assertThat(claims.get("roles")).asInstanceOf(LIST).containsExactly("ROLE_DRIVER");
    assertThat(claims).doesNotContainKey("permissions");
  }

  @Test
  void refreshWithOnlyTheClientIdRotatesBothTokens() throws Exception {
    String firstRefreshToken =
        exchangeAuthorizationCode(MOBILE_CLIENT_ID, MOBILE_REDIRECT_URI)
            .get("refresh_token")
            .asText();

    JsonNode refreshed = refresh(MOBILE_CLIENT_ID, firstRefreshToken, status().isOk());

    assertThat(refreshed.hasNonNull("access_token")).isTrue();
    assertThat(refreshed.get("refresh_token").asText()).isNotEqualTo(firstRefreshToken);
  }

  @Test
  void rotatedRefreshTokenCannotBeReused() throws Exception {
    String firstRefreshToken =
        exchangeAuthorizationCode(MOBILE_CLIENT_ID, MOBILE_REDIRECT_URI)
            .get("refresh_token")
            .asText();
    refresh(MOBILE_CLIENT_ID, firstRefreshToken, status().isOk());

    JsonNode error = refresh(MOBILE_CLIENT_ID, firstRefreshToken, status().isBadRequest());

    assertThat(error.get("error").asText()).isEqualTo("invalid_grant");
  }

  @Test
  void revokeWithOnlyTheClientIdInvalidatesTheRefreshToken() throws Exception {
    String refreshToken =
        exchangeAuthorizationCode(MOBILE_CLIENT_ID, MOBILE_REDIRECT_URI)
            .get("refresh_token")
            .asText();

    mockMvc
        .perform(
            post("/oauth2/revoke")
                .params(form("token", refreshToken, "client_id", MOBILE_CLIENT_ID)))
        .andExpect(status().isOk());

    JsonNode error = refresh(MOBILE_CLIENT_ID, refreshToken, status().isBadRequest());
    assertThat(error.get("error").asText()).isEqualTo("invalid_grant");
  }

  @Test
  void revokeFromAnUnknownClientIsRejectedAsInvalidClient() throws Exception {
    mockMvc
        .perform(
            post("/oauth2/revoke").params(form("token", "whatever", "client_id", "unknown-app")))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error").value("invalid_client"));
  }

  @Test
  void refreshFromAnUnknownClientIsRejectedAsInvalidClient() throws Exception {
    mockMvc
        .perform(
            post("/oauth2/token")
                .params(
                    form(
                        "grant_type",
                        "refresh_token",
                        "refresh_token",
                        "whatever",
                        "client_id",
                        "unknown-app")))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.error").value("invalid_client"));
  }

  @Test
  void passwordGrantRefreshAfterEmailChangeKeepsTheOriginalUserUid() throws Exception {
    String refreshToken = passwordGrant(DRIVER_EMAIL, "secret1").get("refresh_token").asText();

    driverUser.setEmail("driver-new@vanep.com");
    users.saveAndFlush(driverUser);

    JsonNode refreshed = refresh(MOBILE_CLIENT_ID, refreshToken, status().isOk());
    var claims = jwtDecoder.decode(refreshed.get("access_token").asText()).getClaims();

    assertThat(claims).containsEntry("uid", driverUser.getToken());
    assertThat(claims).containsEntry("user_type", "DRIVER");
  }

  @Test
  void passwordGrantRefreshAfterEmailChangeAndEmailReuseNeverIssuesTheOtherAccount()
      throws Exception {
    String refreshToken = passwordGrant(DRIVER_EMAIL, "secret1").get("refresh_token").asText();

    driverUser.setEmail("driver-moved@vanep.com");
    users.saveAndFlush(driverUser);

    UserModel other = new UserModel();
    other.setType(UserType.CLIENT);
    other.setName("Other User");
    other.setEmail(DRIVER_EMAIL);
    other.setDocument("39053344705");
    other.setVerified(true);
    users.saveAndFlush(other);

    JsonNode refreshed = refresh(MOBILE_CLIENT_ID, refreshToken, status().isOk());
    var claims = jwtDecoder.decode(refreshed.get("access_token").asText()).getClaims();

    assertThat(claims).containsEntry("uid", driverUser.getToken());
    assertThat(claims).containsEntry("user_type", "DRIVER");
  }

  @Test
  void webAuthorizationCodeRefreshAfterEmailChangeKeepsTheOriginalUserUid() throws Exception {
    String refreshToken =
        exchangeAuthorizationCode(WEB_CLIENT_ID, WEB_REDIRECT_URI).get("refresh_token").asText();

    driverUser.setEmail("web-driver-new@vanep.com");
    users.saveAndFlush(driverUser);

    JsonNode refreshed = refreshAsWebClient(refreshToken, status().isOk());
    var claims = jwtDecoder.decode(refreshed.get("access_token").asText()).getClaims();

    assertThat(claims).containsEntry("uid", driverUser.getToken());
  }

  @Test
  void webOidcAuthorizationCodeRefreshAfterEmailChangeKeepsTheOriginalUserUid() throws Exception {
    Instant now = Instant.now();
    OidcIdToken idToken =
        new OidcIdToken(
            "id-token-web",
            now,
            now.plusSeconds(300),
            Map.of("sub", "google-web-sub", "email", DRIVER_EMAIL));
    OidcUserInfo userInfo =
        new OidcUserInfo(
            Map.of("sub", "google-web-sub", "email", DRIVER_EMAIL, "uid", driverUser.getToken()));
    DefaultOidcUser oidcUser =
        new DefaultOidcUser(
            List.of(new SimpleGrantedAuthority("ROLE_DRIVER")), idToken, userInfo, "email");
    OAuth2AuthenticationToken oidcAuth =
        new OAuth2AuthenticationToken(oidcUser, oidcUser.getAuthorities(), "google");

    MvcResult authResult =
        mockMvc
            .perform(
                get("/oauth2/authorize")
                    .queryParam("response_type", "code")
                    .queryParam("client_id", WEB_CLIENT_ID)
                    .queryParam("redirect_uri", WEB_REDIRECT_URI)
                    .queryParam("scope", "read write")
                    .queryParam("code_challenge", codeChallenge())
                    .queryParam("code_challenge_method", "S256")
                    .with(authentication(oidcAuth)))
            .andExpect(status().is3xxRedirection())
            .andReturn();
    String code =
        UriComponentsBuilder.fromUri(URI.create(authResult.getResponse().getRedirectedUrl()))
            .build()
            .getQueryParams()
            .getFirst("code");

    MvcResult tokenResult =
        mockMvc
            .perform(
                post("/oauth2/token")
                    .params(
                        form(
                            "grant_type",
                            "authorization_code",
                            "code",
                            code,
                            "redirect_uri",
                            WEB_REDIRECT_URI,
                            "client_id",
                            WEB_CLIENT_ID,
                            "client_secret",
                            WEB_CLIENT_SECRET,
                            "code_verifier",
                            CODE_VERIFIER)))
            .andExpect(status().isOk())
            .andReturn();
    String refreshToken =
        objectMapper
            .readTree(tokenResult.getResponse().getContentAsString())
            .get("refresh_token")
            .asText();

    driverUser.setEmail("oidc-driver-new@vanep.com");
    users.saveAndFlush(driverUser);

    JsonNode refreshed = refreshAsWebClient(refreshToken, status().isOk());
    var claims = jwtDecoder.decode(refreshed.get("access_token").asText()).getClaims();

    assertThat(claims).containsEntry("uid", driverUser.getToken());
  }

  @Test
  void refreshOfRemovedAccountIsRejectedWithInvalidGrant() throws Exception {
    String refreshToken = passwordGrant(DRIVER_EMAIL, "secret1").get("refresh_token").asText();

    users.delete(driverUser);

    JsonNode error = refresh(MOBILE_CLIENT_ID, refreshToken, status().isBadRequest());

    assertThat(error.get("error").asText()).isEqualTo("invalid_grant");
  }

  @Test
  void refreshOfAuthorizationWithEmailOnlyPrincipalIsRejectedWithInvalidGrant() throws Exception {
    RegisteredClient mobileClient = registeredClients.findByClientId(MOBILE_CLIENT_ID);
    Instant now = Instant.now();
    String legacyRefresh = "legacy-email-only-refresh-token";
    OAuth2Authorization legacy =
        OAuth2Authorization.withRegisteredClient(mobileClient)
            .principalName(DRIVER_EMAIL)
            .authorizationGrantType(MobileAuthorizationGrantTypes.PASSWORD)
            .authorizedScopes(Set.of("read", "write"))
            .attribute(
                Principal.class.getName(),
                UsernamePasswordAuthenticationToken.authenticated(
                    DRIVER_EMAIL, null, List.of(new SimpleGrantedAuthority("ROLE_DRIVER"))))
            .accessToken(
                new OAuth2AccessToken(
                    OAuth2AccessToken.TokenType.BEARER,
                    "legacy-access-token",
                    now,
                    now.plusSeconds(300),
                    Set.of("read", "write")))
            .refreshToken(new OAuth2RefreshToken(legacyRefresh, now, now.plusSeconds(3600)))
            .build();
    authorizations.save(legacy);

    JsonNode error = refresh(MOBILE_CLIENT_ID, legacyRefresh, status().isBadRequest());

    assertThat(error.get("error").asText()).isEqualTo("invalid_grant");
  }

  private JsonNode passwordGrant(String username, String password) throws Exception {
    MvcResult result =
        mockMvc
            .perform(
                post("/oauth2/token")
                    .params(
                        form(
                            "grant_type",
                            MobileAuthorizationGrantTypes.PASSWORD.getValue(),
                            "username",
                            username,
                            "password",
                            password,
                            "client_id",
                            MOBILE_CLIENT_ID)))
            .andExpect(status().isOk())
            .andReturn();
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  private JsonNode refreshAsWebClient(
      String refreshToken, org.springframework.test.web.servlet.ResultMatcher expectedStatus)
      throws Exception {
    MvcResult result =
        mockMvc
            .perform(
                post("/oauth2/token")
                    .params(
                        form(
                            "grant_type",
                            "refresh_token",
                            "refresh_token",
                            refreshToken,
                            "client_id",
                            WEB_CLIENT_ID,
                            "client_secret",
                            WEB_CLIENT_SECRET)))
            .andExpect(expectedStatus)
            .andReturn();
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  private JsonNode refresh(
      String clientId,
      String refreshToken,
      org.springframework.test.web.servlet.ResultMatcher expectedStatus)
      throws Exception {
    MvcResult result =
        mockMvc
            .perform(
                post("/oauth2/token")
                    .params(
                        form(
                            "grant_type",
                            "refresh_token",
                            "refresh_token",
                            refreshToken,
                            "client_id",
                            clientId)))
            .andExpect(expectedStatus)
            .andReturn();
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  private JsonNode exchangeAuthorizationCode(String clientId, String redirectUri) throws Exception {
    String code = authorizationCodeFor(clientId, redirectUri);
    MultiValueMap<String, String> parameters =
        form(
            "grant_type",
            "authorization_code",
            "code",
            code,
            "redirect_uri",
            redirectUri,
            "client_id",
            clientId,
            "code_verifier",
            CODE_VERIFIER);
    if (WEB_CLIENT_ID.equals(clientId)) {
      parameters.add("client_secret", WEB_CLIENT_SECRET);
    }
    MvcResult result =
        mockMvc
            .perform(post("/oauth2/token").params(parameters))
            .andExpect(status().isOk())
            .andReturn();
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  private String authorizationCodeFor(String clientId, String redirectUri) throws Exception {
    MvcResult result =
        mockMvc
            .perform(
                get("/oauth2/authorize")
                    .queryParam("response_type", "code")
                    .queryParam("client_id", clientId)
                    .queryParam("redirect_uri", redirectUri)
                    .queryParam("scope", "read write")
                    .queryParam("code_challenge", codeChallenge())
                    .queryParam("code_challenge_method", "S256")
                    .with(
                        user(
                            new VanepUserDetails(
                                driverUser.getEmail(),
                                driverUser.getPassword(),
                                driverUser.getToken(),
                                true,
                                true,
                                List.of(new SimpleGrantedAuthority("ROLE_DRIVER"))))))
            .andExpect(status().is3xxRedirection())
            .andReturn();
    String location = result.getResponse().getRedirectedUrl();
    return UriComponentsBuilder.fromUri(URI.create(location))
        .build()
        .getQueryParams()
        .getFirst("code");
  }

  private static String codeChallenge() throws Exception {
    byte[] digest =
        MessageDigest.getInstance("SHA-256").digest(CODE_VERIFIER.getBytes(StandardCharsets.UTF_8));
    return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
  }

  private static MultiValueMap<String, String> form(String... keysAndValues) {
    MultiValueMap<String, String> parameters = new LinkedMultiValueMap<>();
    for (int index = 0; index < keysAndValues.length; index += 2) {
      parameters.add(keysAndValues[index], keysAndValues[index + 1]);
    }
    return parameters;
  }

  private UserModel persistDriver() {
    UserModel user = new UserModel();
    user.setType(UserType.DRIVER);
    user.setName("Mobile Driver");
    user.setEmail(DRIVER_EMAIL);
    user.setDocument("52998224725");
    user.setPassword(passwordEncoder.encode("secret1"));
    user.setVerified(true);
    UserModel saved = users.save(user);

    DriverModel driver = new DriverModel();
    driver.setUser(saved);
    driver.setDisplayName(driver.getUser().getName());
    driver.setApprovalStatus(DriverApprovalStatus.PENDING);
    drivers.save(driver);
    return saved;
  }
}
