package br.com.vanep.auth.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.notNullValue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import br.com.vanep.auth.mail.MailService;
import br.com.vanep.auth.token.SecureTokens;
import br.com.vanep.auth.verification.EmailVerificationTokenRepository;
import br.com.vanep.auth.verification.model.EmailVerificationTokenModel;
import br.com.vanep.user.UserProfileFieldLimits;
import br.com.vanep.user.enums.Gender;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class ProfileControllerTest {

  private static final String EMAIL = "profile@vanep.com";
  private static final String DOCUMENT = "12345678901";
  private static final LocalDate BIRTH_DATE = LocalDate.of(1990, 5, 15);

  @Autowired private WebApplicationContext context;
  @Autowired private UserRepository users;
  @Autowired private EmailVerificationTokenRepository verificationTokens;
  @Autowired private JdbcTemplate jdbc;
  @MockitoSpyBean private MailService mail;

  private MockMvc mockMvc;
  private String uid;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

    UserModel user = new UserModel();
    user.setType(UserType.CLIENT);
    user.setName("Tester");
    user.setEmail(EMAIL);
    user.setDocument(DOCUMENT);
    user.setBirthDate(BIRTH_DATE);
    user.setGender(Gender.FEMALE);
    user.setPhone("11999999999");
    user.setVerified(true);
    user = users.save(user);
    uid = user.getToken();
  }

  @Test
  void patchMeRequiresAuthentication() throws Exception {
    mockMvc
        .perform(
            patch("/api/user/me")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"New Name\"}"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void patchMeHappyPathUpdatesNamePhoneGenderAndLeavesDocumentBirthDate() throws Exception {
    mockMvc
        .perform(
            patch("/api/user/me")
                .with(jwt().jwt(token -> token.claim("uid", uid).subject(EMAIL)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {
                      "name": "Updated Name",
                      "phone": "11888888888",
                      "gender": "MALE"
                    }
                    """))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.name").value("Updated Name"))
        .andExpect(jsonPath("$.phone").value("11888888888"))
        .andExpect(jsonPath("$.gender").value("MALE"))
        .andExpect(jsonPath("$.document").value(DOCUMENT))
        .andExpect(jsonPath("$.birthDate").value("1990-05-15"))
        .andExpect(jsonPath("$.email").value(EMAIL))
        .andExpect(jsonPath("$.token").value(uid));

    UserModel reloaded = users.findByToken(uid).orElseThrow();
    assertThat(reloaded.getName()).isEqualTo("Updated Name");
    assertThat(reloaded.getPhone()).isEqualTo("11888888888");
    assertThat(reloaded.getGender()).isEqualTo(Gender.MALE);
    assertThat(reloaded.getDocument()).isEqualTo(DOCUMENT);
    assertThat(reloaded.getBirthDate()).isEqualTo(BIRTH_DATE);
    assertThat(reloaded.getLastNameChangeAt()).isNotNull();
    assertThat(reloaded.getLastPhoneChangeAt()).isNotNull();
  }

  @Test
  void patchMeExplicitNullGenderClearsAndLeavesOtherFields() throws Exception {
    mockMvc
        .perform(
            patch("/api/user/me")
                .with(jwt().jwt(token -> token.claim("uid", uid).subject(EMAIL)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"gender\":null}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.gender").doesNotExist())
        .andExpect(jsonPath("$.name").value("Tester"))
        .andExpect(jsonPath("$.phone").value("11999999999"))
        .andExpect(jsonPath("$.document").value(DOCUMENT))
        .andExpect(jsonPath("$.birthDate").value("1990-05-15"));

    UserModel reloaded = users.findByToken(uid).orElseThrow();
    assertThat(reloaded.getGender()).isNull();
    assertThat(reloaded.getName()).isEqualTo("Tester");
    assertThat(reloaded.getPhone()).isEqualTo("11999999999");
    assertThat(reloaded.getDocument()).isEqualTo(DOCUMENT);
    assertThat(reloaded.getBirthDate()).isEqualTo(BIRTH_DATE);
    assertThat(reloaded.getLastNameChangeAt()).isNull();
    assertThat(reloaded.getLastPhoneChangeAt()).isNull();
  }

  @Test
  void patchMeBlankPhoneReturns400() throws Exception {
    mockMvc
        .perform(
            patch("/api/user/me")
                .with(jwt().jwt(token -> token.claim("uid", uid).subject(EMAIL)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"phone\":\"\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("user.profile.phone.blank"))
        .andExpect(jsonPath("$.field").value("phone"))
        .andExpect(jsonPath("$.detail").value(notNullValue()))
        .andExpect(jsonPath("$.retryAfter").doesNotExist());

    UserModel reloaded = users.findByToken(uid).orElseThrow();
    assertThat(reloaded.getPhone()).isEqualTo("11999999999");
    assertThat(reloaded.getDocument()).isEqualTo(DOCUMENT);
    assertThat(reloaded.getBirthDate()).isEqualTo(BIRTH_DATE);
  }

  @Test
  void patchMeNameCooldownReturns409WithStructuredBody() throws Exception {
    UserModel user = users.findByToken(uid).orElseThrow();
    Instant lastChange = Instant.now().minus(5, ChronoUnit.DAYS);
    user.setLastNameChangeAt(lastChange);
    users.save(user);

    mockMvc
        .perform(
            patch("/api/user/me")
                .with(jwt().jwt(token -> token.claim("uid", uid).subject(EMAIL)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Blocked Name\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("user.profile.name.cooldown"))
        .andExpect(jsonPath("$.field").value("name"))
        .andExpect(jsonPath("$.detail").value(notNullValue()))
        .andExpect(jsonPath("$.retryAfter").value(notNullValue()));

    UserModel reloaded = users.findByToken(uid).orElseThrow();
    assertThat(reloaded.getName()).isEqualTo("Tester");
    assertThat(reloaded.getDocument()).isEqualTo(DOCUMENT);
    assertThat(reloaded.getBirthDate()).isEqualTo(BIRTH_DATE);
  }

  @Test
  void getMeShowsActivePendingEmailAndCooldownHints() throws Exception {
    UserModel user = users.findByToken(uid).orElseThrow();
    Instant lastNameChange =
        Instant.now().truncatedTo(ChronoUnit.SECONDS).minus(5, ChronoUnit.DAYS);
    user.setPendingEmail("pending-active@vanep.com");
    user.setLastNameChangeAt(lastNameChange);
    users.save(user);

    EmailVerificationTokenModel token = new EmailVerificationTokenModel();
    token.setUserId(user.getId());
    token.setTokenHash(SecureTokens.hash("open-token-for-me"));
    token.setExpiresAt(Instant.now().plus(1, ChronoUnit.DAYS));
    verificationTokens.save(token);

    Instant expectedAvailableAt = lastNameChange.plus(30, ChronoUnit.DAYS);

    mockMvc
        .perform(get("/api/user/me").with(jwt().jwt(t -> t.claim("uid", uid).subject(EMAIL))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pendingEmail").value("pending-active@vanep.com"))
        .andExpect(jsonPath("$.nameChangeAvailableAt").value(expectedAvailableAt.toString()))
        .andExpect(jsonPath("$.phoneChangeAvailableAt").doesNotExist())
        .andExpect(jsonPath("$.emailChangeAvailableAt").doesNotExist());
  }

  @Test
  void getMeHidesGhostPendingWhenTokenExpired() throws Exception {
    UserModel user = users.findByToken(uid).orElseThrow();
    user.setPendingEmail("ghost@vanep.com");
    users.save(user);

    EmailVerificationTokenModel token = new EmailVerificationTokenModel();
    token.setUserId(user.getId());
    token.setTokenHash(SecureTokens.hash("expired-token-for-me"));
    token.setExpiresAt(Instant.now().minus(1, ChronoUnit.HOURS));
    verificationTokens.save(token);

    mockMvc
        .perform(get("/api/user/me").with(jwt().jwt(t -> t.claim("uid", uid).subject(EMAIL))))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.pendingEmail").doesNotExist());
  }

  @Test
  void emailChangeRequiresAuthentication() throws Exception {
    mockMvc
        .perform(
            post("/api/user/me/email-change")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"new@vanep.com\"}"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void emailChangeHappyPathSetsPendingAndSendsToNewAddress() throws Exception {
    mockMvc
        .perform(
            post("/api/user/me/email-change")
                .with(jwt().jwt(token -> token.claim("uid", uid).subject(EMAIL)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"new@vanep.com\"}"))
        .andExpect(status().isNoContent());

    UserModel reloaded = users.findByToken(uid).orElseThrow();
    assertThat(reloaded.getPendingEmail()).isEqualTo("new@vanep.com");
    assertThat(reloaded.getEmail()).isEqualTo(EMAIL);
    assertThat(reloaded.getLastEmailChangeAt()).isNull();

    ArgumentCaptor<Map<String, Object>> vars = ArgumentCaptor.captor();
    verify(mail).send(eq("new@vanep.com"), anyString(), eq("email/email-change"), vars.capture());
    assertThat(vars.getValue().get("link").toString()).contains("/verify-email?token=");
  }

  @Test
  void emailChangeDuplicateReturns409StructuredBody() throws Exception {
    UserModel other = new UserModel();
    other.setType(UserType.CLIENT);
    other.setName("Other");
    other.setEmail("taken@vanep.com");
    other.setDocument("98765432100");
    other.setBirthDate(BIRTH_DATE);
    other.setGender(Gender.MALE);
    other.setVerified(true);
    users.save(other);

    mockMvc
        .perform(
            post("/api/user/me/email-change")
                .with(jwt().jwt(token -> token.claim("uid", uid).subject(EMAIL)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"taken@vanep.com\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("auth.signup.email.duplicate"))
        .andExpect(jsonPath("$.field").value("email"))
        .andExpect(jsonPath("$.detail").value(notNullValue()))
        .andExpect(jsonPath("$.retryAfter").doesNotExist());

    UserModel reloaded = users.findByToken(uid).orElseThrow();
    assertThat(reloaded.getPendingEmail()).isNull();
    assertThat(reloaded.getEmail()).isEqualTo(EMAIL);
  }

  @Test
  void emailChangeSameAsCurrentReturns400() throws Exception {
    mockMvc
        .perform(
            post("/api/user/me/email-change")
                .with(jwt().jwt(token -> token.claim("uid", uid).subject(EMAIL)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + EMAIL + "\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("user.profile.email.same"))
        .andExpect(jsonPath("$.field").value("email"))
        .andExpect(jsonPath("$.detail").value(notNullValue()))
        .andExpect(jsonPath("$.retryAfter").doesNotExist());
  }

  @Test
  void emailChangeWithPlusReturns400StructuredBody() throws Exception {
    mockMvc
        .perform(
            post("/api/user/me/email-change")
                .with(jwt().jwt(token -> token.claim("uid", uid).subject(EMAIL)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"maria+vanep@gmail.com\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("validation.failed"))
        .andExpect(jsonPath("$.field").value("email"))
        .andExpect(jsonPath("$.errors[?(@.code == 'user.email.plus_not_allowed')]").exists())
        .andExpect(jsonPath("$.retryAfter").doesNotExist());

    UserModel reloaded = users.findByToken(uid).orElseThrow();
    assertThat(reloaded.getPendingEmail()).isNull();
  }

  @Test
  void emailChangeTooLongReturns400StructuredBody() throws Exception {
    String tooLong = "a".repeat(UserProfileFieldLimits.EMAIL_MAX) + "@x.co";
    mockMvc
        .perform(
            post("/api/user/me/email-change")
                .with(jwt().jwt(token -> token.claim("uid", uid).subject(EMAIL)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + tooLong + "\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("validation.failed"))
        .andExpect(jsonPath("$.field").value("email"))
        .andExpect(jsonPath("$.errors[?(@.code == 'user.profile.email.too_long')]").exists())
        .andExpect(jsonPath("$.retryAfter").doesNotExist());
  }

  @Test
  void patchMeNameTooLongReturns400() throws Exception {
    String tooLong = "a".repeat(UserProfileFieldLimits.NAME_MAX + 1);
    mockMvc
        .perform(
            patch("/api/user/me")
                .with(jwt().jwt(token -> token.claim("uid", uid).subject(EMAIL)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + tooLong + "\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("user.profile.name.too_long"))
        .andExpect(jsonPath("$.field").value("name"))
        .andExpect(jsonPath("$.retryAfter").doesNotExist());
  }

  @Test
  void patchMePhoneTooLongReturns400() throws Exception {
    String tooLong = "1".repeat(UserProfileFieldLimits.PHONE_MAX + 1);
    mockMvc
        .perform(
            patch("/api/user/me")
                .with(jwt().jwt(token -> token.claim("uid", uid).subject(EMAIL)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"phone\":\"" + tooLong + "\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("user.profile.phone.too_long"))
        .andExpect(jsonPath("$.field").value("phone"))
        .andExpect(jsonPath("$.retryAfter").doesNotExist());
  }

  @Test
  void emailChangeBlankReturns400StructuredBody() throws Exception {
    mockMvc
        .perform(
            post("/api/user/me/email-change")
                .with(jwt().jwt(token -> token.claim("uid", uid).subject(EMAIL)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("validation.failed"))
        .andExpect(jsonPath("$.field").value("email"))
        .andExpect(jsonPath("$.errors[0].code").value("user.profile.email.required"))
        .andExpect(jsonPath("$.retryAfter").doesNotExist());
  }

  @Test
  void emailChangeInvalidReturns400StructuredBody() throws Exception {
    mockMvc
        .perform(
            post("/api/user/me/email-change")
                .with(jwt().jwt(token -> token.claim("uid", uid).subject(EMAIL)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"not-an-email\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("validation.failed"))
        .andExpect(jsonPath("$.field").value("email"))
        .andExpect(jsonPath("$.errors[0].code").value("user.profile.email.invalid"))
        .andExpect(jsonPath("$.retryAfter").doesNotExist());
  }

  @Test
  void emailChangeThenVerifyPromotesPending() throws Exception {
    String rawToken = requestEmailChangeAndCaptureToken("promote@vanep.com");

    mockMvc
        .perform(get("/verify-email").param("token", rawToken))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/login?verified"));

    UserModel reloaded = users.findByToken(uid).orElseThrow();
    assertThat(reloaded.getEmail()).isEqualTo("promote@vanep.com");
    assertThat(reloaded.getPendingEmail()).isNull();
    assertThat(reloaded.isVerified()).isTrue();
    assertThat(reloaded.getLastEmailChangeAt()).isNotNull();
  }

  @Test
  void emailChangeAThenBOldLinkFailsAndLatestConfirmsB() throws Exception {
    String tokenA = requestEmailChangeAndCaptureToken("a@vanep.com");
    elapseResendCooldown();
    String tokenB = requestEmailChangeAndCaptureToken("b@vanep.com");

    UserModel afterReplace = users.findByToken(uid).orElseThrow();
    assertThat(afterReplace.getPendingEmail()).isEqualTo("b@vanep.com");
    assertThat(afterReplace.getEmail()).isEqualTo(EMAIL);

    List<EmailVerificationTokenModel> allTokens = verificationTokens.findAll();
    assertThat(allTokens).hasSize(2);
    assertThat(allTokens.stream().filter(t -> t.getConsumedAt() != null).count()).isEqualTo(1);

    mockMvc.perform(get("/verify-email").param("token", tokenA)).andExpect(status().isOk());

    UserModel afterOldLink = users.findByToken(uid).orElseThrow();
    assertThat(afterOldLink.getEmail()).isEqualTo(EMAIL);
    assertThat(afterOldLink.getPendingEmail()).isEqualTo("b@vanep.com");

    mockMvc
        .perform(get("/verify-email").param("token", tokenB))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/login?verified"));

    UserModel afterConfirm = users.findByToken(uid).orElseThrow();
    assertThat(afterConfirm.getEmail()).isEqualTo("b@vanep.com");
    assertThat(afterConfirm.getPendingEmail()).isNull();
    assertThat(afterConfirm.getLastEmailChangeAt()).isNotNull();
  }

  @Test
  void verifyPendingDuplicateRedirectsWithEmailTaken() throws Exception {
    UserModel other = new UserModel();
    other.setType(UserType.CLIENT);
    other.setName("Other");
    other.setEmail("dup-confirm@vanep.com");
    other.setDocument("11122233344");
    other.setBirthDate(BIRTH_DATE);
    other.setGender(Gender.MALE);
    other.setVerified(true);
    users.save(other);

    UserModel user = users.findByToken(uid).orElseThrow();
    user.setPendingEmail("dup-confirm@vanep.com");
    users.save(user);

    String raw = "manual-verify-token";
    EmailVerificationTokenModel token = new EmailVerificationTokenModel();
    token.setUserId(user.getId());
    token.setTokenHash(SecureTokens.hash(raw));
    token.setExpiresAt(Instant.now().plusSeconds(3600));
    verificationTokens.save(token);

    mockMvc
        .perform(get("/verify-email").param("token", raw))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/login?email_taken"));

    UserModel reloaded = users.findByToken(uid).orElseThrow();
    assertThat(reloaded.getEmail()).isEqualTo(EMAIL);
    assertThat(reloaded.getPendingEmail()).isEqualTo("dup-confirm@vanep.com");
  }

  @Test
  void emailChangeToAnAddressTakenInAnotherCaseReturns409() throws Exception {
    persistOtherUser("taken@vanep.com");

    mockMvc
        .perform(emailChangeRequest("Taken@Vanep.com"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("auth.signup.email.duplicate"))
        .andExpect(jsonPath("$.field").value("email"));

    assertThat(users.findByToken(uid).orElseThrow().getPendingEmail()).isNull();
  }

  @Test
  void emailChangeToTheOwnAddressInAnotherCaseReturns400() throws Exception {
    mockMvc
        .perform(emailChangeRequest("Profile@Vanep.com"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("user.profile.email.same"));

    assertThat(users.findByToken(uid).orElseThrow().getPendingEmail()).isNull();
  }

  @Test
  void confirmingAnAddressTakenMeanwhileInAnotherCaseKeepsTheCurrentEmail() throws Exception {
    String rawToken = requestEmailChangeAndCaptureToken("Wanted@vanep.com");
    persistOtherUser("wanted@vanep.com");

    mockMvc
        .perform(get("/verify-email").param("token", rawToken))
        .andExpect(status().is3xxRedirection())
        .andExpect(redirectedUrl("/login?email_taken"));

    assertThat(users.findByToken(uid).orElseThrow().getEmail()).isEqualTo(EMAIL);
  }

  @Test
  void resendDuringAnEmailChangeSendsANewLinkThatConfirmsIt() throws Exception {
    String firstToken = requestEmailChangeAndCaptureToken("resent@vanep.com");
    elapseResendCooldown();

    requestResend(EMAIL);

    verify(mail, Mockito.times(2))
        .send(eq("resent@vanep.com"), anyString(), eq("email/email-change"), anyMap());
    String resentToken = captureLastToken("resent@vanep.com");
    assertThat(resentToken).isNotEqualTo(firstToken);
    mockMvc
        .perform(get("/verify-email").param("token", resentToken))
        .andExpect(redirectedUrl("/login?verified"));
    assertThat(users.findByToken(uid).orElseThrow().getEmail()).isEqualTo("resent@vanep.com");
  }

  @Test
  void resendAfterTheEmailChangeWasConfirmedSendsNothing() throws Exception {
    String rawToken = requestEmailChangeAndCaptureToken("done@vanep.com");
    mockMvc.perform(get("/verify-email").param("token", rawToken));
    elapseResendCooldown();

    requestResend("done@vanep.com");

    verify(mail, Mockito.times(1)).send(anyString(), anyString(), anyString(), anyMap());
  }

  @Test
  void emailChangeTwiceInARowIsRejectedByTheResendCooldown() throws Exception {
    requestEmailChangeAndCaptureToken("first@vanep.com");

    mockMvc
        .perform(
            post("/api/user/me/email-change")
                .with(jwt().jwt(token -> token.claim("uid", uid).subject(EMAIL)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"second@vanep.com\"}"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("user.profile.email.resend.cooldown"))
        .andExpect(jsonPath("$.field").value("email"))
        .andExpect(jsonPath("$.retryAfter").value(notNullValue()));

    UserModel reloaded = users.findByToken(uid).orElseThrow();
    assertThat(reloaded.getPendingEmail()).isEqualTo("first@vanep.com");
    assertThat(verificationTokens.findAll()).hasSize(1);
  }

  private void persistOtherUser(String email) {
    UserModel other = new UserModel();
    other.setType(UserType.CLIENT);
    other.setName("Other");
    other.setEmail(email);
    other.setDocument("11122233344");
    other.setBirthDate(BIRTH_DATE);
    other.setGender(Gender.MALE);
    other.setVerified(true);
    users.save(other);
  }

  private MockHttpServletRequestBuilder emailChangeRequest(String newEmail) {
    return post("/api/user/me/email-change")
        .with(jwt().jwt(token -> token.claim("uid", uid).subject(EMAIL)))
        .contentType(MediaType.APPLICATION_JSON)
        .content("{\"email\":\"" + newEmail + "\"}");
  }

  private void requestResend(String email) throws Exception {
    mockMvc
        .perform(
            post("/api/auth/email/verify/resend")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}"))
        .andExpect(status().isAccepted());
  }

  private void elapseResendCooldown() {
    jdbc.update(
        "update email_verification_token set created_at = ?",
        OffsetDateTime.ofInstant(Instant.now().minus(1, ChronoUnit.HOURS), ZoneOffset.UTC));
  }

  private String requestEmailChangeAndCaptureToken(String newEmail) throws Exception {
    mockMvc.perform(emailChangeRequest(newEmail)).andExpect(status().isNoContent());
    return captureLastToken(newEmail);
  }

  private String captureLastToken(String newEmail) {
    ArgumentCaptor<Map<String, Object>> vars = ArgumentCaptor.captor();
    verify(mail, Mockito.atLeastOnce())
        .send(eq(newEmail), anyString(), eq("email/email-change"), vars.capture());
    String link = vars.getValue().get("link").toString();
    return link.substring(link.indexOf("token=") + "token=".length());
  }

  @Test
  void profileValidationErrorsUseUnifiedProblemDetail() throws Exception {
    mockMvc
        .perform(
            post("/api/user/me/email-change")
                .with(jwt().jwt(token -> token.claim("uid", uid).subject(EMAIL)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"not-an-email\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("validation.failed"))
        .andExpect(jsonPath("$.field").value("email"))
        .andExpect(jsonPath("$.errors[0].field").value("email"))
        .andExpect(jsonPath("$.errors[0].code").value("user.profile.email.invalid"));
  }
}
