package br.com.vanep.auth.api;

import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.auth.mail.MailService;
import br.com.vanep.auth.oauth.UserSessionRevoker;
import br.com.vanep.auth.security.UserPasswordService;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class PasswordChangeApiTest {

  private static final String EMAIL = "password-change@vanep.com";
  private static final String CURRENT_PASSWORD = "Current@123";
  private static final String NEW_PASSWORD = "Changed@456";
  private static final String ACCESS_TOKEN = "calling-access-token";

  @Autowired private WebApplicationContext context;
  @Autowired private UserRepository users;
  @Autowired private UserPasswordService userPasswords;
  @MockitoSpyBean private MailService mail;
  @MockitoSpyBean private UserSessionRevoker sessions;

  private MockMvc mockMvc;
  private UserModel user;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    user = new UserModel();
    user.setType(UserType.CLIENT);
    user.setName("Tester");
    user.setEmail(EMAIL);
    user.setDocument("12345678901");
    user.setVerified(true);
    userPasswords.assignEncodedPassword(user, CURRENT_PASSWORD);
    user = users.save(user);
  }

  @Test
  void changesThePasswordEndsOtherSessionsAndTellsTheOwner() throws Exception {
    changePassword(CURRENT_PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());

    signIn(NEW_PASSWORD).andExpect(status().isOk());
    signIn(CURRENT_PASSWORD).andExpect(status().isBadRequest());
    verify(sessions).revokeOthers(user.getToken(), ACCESS_TOKEN);
    verify(mail).send(eq(EMAIL), anyString(), eq("email/password-changed"), anyMap());
  }

  @Test
  void wrongCurrentPasswordChangesNothing() throws Exception {
    changePassword("Wrong@123", NEW_PASSWORD)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("auth.password.current.incorrect"))
        .andExpect(jsonPath("$.detail").value("Senha atual incorreta."))
        .andExpect(jsonPath("$.field").value("currentPassword"));

    assertNothingChanged();
  }

  @Test
  void weakNewPasswordIsRejected() throws Exception {
    for (String weak : new String[] {"Ab@1", "changed@456", "Changed456"}) {
      changePassword(CURRENT_PASSWORD, weak).andExpect(status().isBadRequest());
    }

    assertNothingChanged();
  }

  @Test
  void bothPasswordsAreRequired() throws Exception {
    changePassword("", NEW_PASSWORD).andExpect(status().isBadRequest());
    changePassword(CURRENT_PASSWORD, "").andExpect(status().isBadRequest());

    assertNothingChanged();
  }

  @Test
  void tooManyWrongAttemptsLockTheChangeButNotTheLogin() throws Exception {
    for (int attempt = 0; attempt < 5; attempt++) {
      changePassword("Wrong@123", NEW_PASSWORD).andExpect(status().isBadRequest());
    }

    changePassword(CURRENT_PASSWORD, NEW_PASSWORD)
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("auth.password.change.locked"));

    assertNothingChanged();
  }

  @Test
  void aSuccessfulChangeClearsTheWrongAttempts() throws Exception {
    for (int attempt = 0; attempt < 4; attempt++) {
      changePassword("Wrong@123", NEW_PASSWORD).andExpect(status().isBadRequest());
    }
    changePassword(CURRENT_PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());
    changePassword("Wrong@123", CURRENT_PASSWORD).andExpect(status().isBadRequest());

    changePassword(NEW_PASSWORD, CURRENT_PASSWORD).andExpect(status().isNoContent());
  }

  @Test
  void accountWithoutPasswordCannotChangeIt() throws Exception {
    removePassword();

    changePassword(CURRENT_PASSWORD, NEW_PASSWORD)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("auth.password.not_set"));
  }

  @Test
  void signedOutCallerIsRejected() throws Exception {
    mockMvc
        .perform(
            post("/api/user/me/password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(CURRENT_PASSWORD, NEW_PASSWORD)))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void profileTellsWhetherTheAccountHasAPassword() throws Exception {
    mockMvc
        .perform(get("/api/user/me").with(caller()))
        .andExpect(jsonPath("$.hasPassword").value(true));

    removePassword();

    mockMvc
        .perform(get("/api/user/me").with(caller()))
        .andExpect(jsonPath("$.hasPassword").value(false));
  }

  private void assertNothingChanged() throws Exception {
    signIn(CURRENT_PASSWORD).andExpect(status().isOk());
    verify(sessions, never()).revokeOthers(anyString(), anyString());
    verify(mail, never()).send(anyString(), anyString(), anyString(), anyMap());
  }

  private void removePassword() {
    user.setPassword(null);
    user = users.save(user);
  }

  private RequestPostProcessor caller() {
    return jwt()
        .jwt(token -> token.tokenValue(ACCESS_TOKEN).claim("uid", user.getToken()).subject(EMAIL));
  }

  private ResultActions changePassword(String currentPassword, String newPassword)
      throws Exception {
    return mockMvc.perform(
        post("/api/user/me/password")
            .with(caller())
            .contentType(MediaType.APPLICATION_JSON)
            .content(body(currentPassword, newPassword)));
  }

  private static String body(String currentPassword, String newPassword) {
    return """
        {"currentPassword": "%s", "newPassword": "%s"}
        """
        .formatted(currentPassword, newPassword);
  }

  private ResultActions signIn(String password) throws Exception {
    return mockMvc.perform(
        post("/oauth2/token")
            .param("grant_type", "urn:vanep:params:oauth:grant-type:password")
            .param("client_id", "vanep-mobile")
            .param("username", EMAIL)
            .param("password", password));
  }
}
