package br.com.vanep.auth.signup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import br.com.vanep.auth.dto.SignupEmailCodeRequestDTO;
import br.com.vanep.auth.dto.SignupEmailCodeResponseDTO;
import br.com.vanep.auth.enums.AuthCodePurpose;
import br.com.vanep.auth.exception.SignupDuplicateException;
import br.com.vanep.auth.exception.SignupDuplicateException.DuplicateField;
import br.com.vanep.auth.mail.MailService;
import br.com.vanep.auth.security.RateLimiter;
import br.com.vanep.auth.signup.model.SignupEmailCodeModel;
import br.com.vanep.auth.token.AuthCodeIssuePolicy;
import br.com.vanep.auth.token.SecureCodes;
import br.com.vanep.auth.web.RegistrationService;
import br.com.vanep.shared.error.ApiProblemException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.support.StaticMessageSource;

@ExtendWith(MockitoExtension.class)
class SignupEmailCodeServiceTest {

  private static final Instant NOW = Instant.parse("2026-12-31T12:00:00Z");
  private static final String EMAIL = "ana@vanep.com";
  private static final String ADDRESS = "203.0.113.7";
  private static final int MAX_ATTEMPTS = 5;
  private static final int MAX_PER_DAY = 10;

  @Mock private SignupEmailCodeRepository signupCodes;
  @Mock private RegistrationService registrationService;
  @Mock private MailService mail;
  @Mock private RateLimiter addressLimiter;
  @Mock private RateLimiter burstLimiter;
  @Captor private ArgumentCaptor<Map<String, Object>> mailVariables;
  @Captor private ArgumentCaptor<SignupEmailCodeModel> savedCode;

  private final SecureCodes codes = new SecureCodes("pepper-for-tests");
  private SignupEmailCodeService service;

  @BeforeEach
  void setUp() {
    StaticMessageSource messages = new StaticMessageSource();
    messages.setUseCodeAsDefaultMessage(true);
    lenient().when(addressLimiter.tryAcquire(ADDRESS)).thenReturn(true);
    lenient().when(burstLimiter.tryAcquire(EMAIL)).thenReturn(true);
    service =
        new SignupEmailCodeService(
            signupCodes,
            registrationService,
            mail,
            messages,
            codes,
            new AuthCodeIssuePolicy(60, MAX_PER_DAY),
            addressLimiter,
            burstLimiter,
            Clock.fixed(NOW, ZoneOffset.UTC),
            MAX_ATTEMPTS,
            30);
  }

  @Test
  void sendsACodeAndStoresOnlyItsHashForTheLowercasedEmail() {
    SignupEmailCodeResponseDTO response = service.send(request(" Ana@Vanep.com "), ADDRESS);

    assertThat(response).isEqualTo(new SignupEmailCodeResponseDTO(1800, 60));
    verify(signupCodes).consumeAllActive(EMAIL, NOW);
    verify(signupCodes).save(savedCode.capture());
    verify(mail)
        .send(eq("Ana@Vanep.com"), anyString(), eq("email/signup-code"), mailVariables.capture());
    String code = (String) mailVariables.getValue().get("code");
    assertThat(code).hasSize(6).containsOnlyDigits();
    assertThat(mailVariables.getValue()).doesNotContainKey("link");
    assertThat(savedCode.getValue())
        .satisfies(
            saved -> {
              assertThat(saved.getEmail()).isEqualTo(EMAIL);
              assertThat(saved.getCodeHash())
                  .isNotEqualTo(code)
                  .isEqualTo(codes.hmac(AuthCodePurpose.SIGNUP_EMAIL, EMAIL, code));
              assertThat(saved.getCreatedAt()).isEqualTo(NOW);
              assertThat(saved.getExpiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(30)));
            });
  }

  @Test
  void sendsNothingWhenSomeFieldIsTaken() {
    doThrow(
            new SignupDuplicateException(
                List.of(new DuplicateField("email", "auth.signup.email.duplicate", "taken"))))
        .when(registrationService)
        .rejectDuplicates(EMAIL, "39053344705", null);

    assertThatThrownBy(() -> service.send(request(EMAIL), ADDRESS))
        .isInstanceOf(SignupDuplicateException.class);

    verifyNoInteractions(mail, signupCodes, addressLimiter);
  }

  @Test
  void refusesWithinTheCooldownWithoutTouchingTheLastCode() {
    when(signupCodes.findFirstByEmailOrderByCreatedAtDesc(EMAIL))
        .thenReturn(Optional.of(issuedCode("123456", Duration.ofSeconds(10))));

    assertThatThrownBy(() -> service.send(request(EMAIL), ADDRESS))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            error -> {
              assertThat(error.getCode()).isEqualTo("auth.signup.code.cooldown");
              assertThat(error.getBody().getProperties())
                  .containsEntry("retryAfter", NOW.plusSeconds(50));
            });

    verifyNothingSent();
  }

  @Test
  void allowsAnotherCodeAsSoonAsTheCooldownEnds() {
    when(signupCodes.findFirstByEmailOrderByCreatedAtDesc(EMAIL))
        .thenReturn(Optional.of(issuedCode("123456", Duration.ofSeconds(60))));

    service.send(request(EMAIL), ADDRESS);

    verify(signupCodes).save(any());
  }

  @Test
  void refusesBeyondTheDailyLimitUntilTheOldestCodeLeavesTheWindow() {
    Instant windowStart = NOW.minus(Duration.ofHours(24));
    when(signupCodes.countByEmailAndCreatedAtAfter(EMAIL, windowStart))
        .thenReturn((long) MAX_PER_DAY);
    when(signupCodes.findFirstByEmailAndCreatedAtAfterOrderByCreatedAtAsc(EMAIL, windowStart))
        .thenReturn(Optional.of(issuedCode("123456", Duration.ofHours(20))));

    assertThatThrownBy(() -> service.send(request(EMAIL), ADDRESS))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            error -> {
              assertThat(error.getCode()).isEqualTo("auth.signup.code.daily_limit");
              assertThat(error.getBody().getProperties())
                  .containsEntry("retryAfter", NOW.plus(Duration.ofHours(4)));
            });

    verifyNothingSent();
  }

  @Test
  void refusesBeyondTheAddressLimit() {
    when(addressLimiter.tryAcquire(ADDRESS)).thenReturn(false);

    assertThatThrownBy(() -> service.send(request(EMAIL), ADDRESS))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            error -> assertThat(error.getCode()).isEqualTo("request.rate_limited"));

    verifyNothingSent();
  }

  @Test
  void refusesARequestThatRunsTogetherWithAnotherForTheSameEmail() {
    when(burstLimiter.tryAcquire(EMAIL)).thenReturn(false);

    assertThatThrownBy(() -> service.send(request(" Ana@Vanep.com "), ADDRESS))
        .isInstanceOfSatisfying(
            ApiProblemException.class,
            error -> {
              assertThat(error.getCode()).isEqualTo("auth.signup.code.cooldown");
              assertThat(error.getBody().getProperties())
                  .containsEntry("retryAfter", NOW.plusSeconds(60));
            });

    verifyNothingSent();
  }

  @Test
  void consumesTheCorrectCodeWhateverTheEmailCase() {
    SignupEmailCodeModel active = issuedCode("123456", Duration.ofMinutes(1));
    when(signupCodes.lockLatestActive(EMAIL, NOW)).thenReturn(Optional.of(active));

    assertThat(service.consume("ANA@vanep.com ", "123456")).isTrue();

    assertThat(active.getConsumedAt()).isEqualTo(NOW);
    assertThat(active.getFailedAttempts()).isZero();
  }

  @Test
  void countsAWrongCodeAndKeepsTheRightOneUsable() {
    SignupEmailCodeModel active = issuedCode("123456", Duration.ofMinutes(1));
    when(signupCodes.lockLatestActive(EMAIL, NOW)).thenReturn(Optional.of(active));

    assertThat(service.consume(EMAIL, "654321")).isFalse();

    assertThat(active.getFailedAttempts()).isEqualTo(1);
    assertThat(active.getConsumedAt()).isNull();
  }

  @Test
  void invalidatesTheCodeOnTheLastAllowedAttempt() {
    SignupEmailCodeModel active = issuedCode("123456", Duration.ofMinutes(1));
    active.setFailedAttempts(MAX_ATTEMPTS - 1);
    when(signupCodes.lockLatestActive(EMAIL, NOW)).thenReturn(Optional.of(active));

    assertThat(service.consume(EMAIL, "654321")).isFalse();

    assertThat(active.getConsumedAt()).isEqualTo(NOW);
  }

  @Test
  void refusesWhenThereIsNoActiveCode() {
    when(signupCodes.lockLatestActive(EMAIL, NOW)).thenReturn(Optional.empty());

    assertThat(service.consume(EMAIL, "123456")).isFalse();
  }

  @Test
  void deletesOnlyCodesOutsideTheDailyWindow() {
    when(signupCodes.deleteCreatedBefore(NOW.minus(Duration.ofHours(24)))).thenReturn(3);

    assertThat(service.deleteOld(NOW)).isEqualTo(3);
  }

  private void verifyNothingSent() {
    verify(signupCodes, never()).consumeAllActive(any(), any());
    verify(signupCodes, never()).save(any());
    verify(mail, never()).send(anyString(), anyString(), anyString(), anyMap());
  }

  private static SignupEmailCodeRequestDTO request(String email) {
    return new SignupEmailCodeRequestDTO(email, "39053344705", null);
  }

  private SignupEmailCodeModel issuedCode(String code, Duration age) {
    SignupEmailCodeModel signupCode = new SignupEmailCodeModel();
    signupCode.setEmail(EMAIL);
    signupCode.setCodeHash(codes.hmac(AuthCodePurpose.SIGNUP_EMAIL, EMAIL, code));
    signupCode.setCreatedAt(NOW.minus(age));
    signupCode.setExpiresAt(NOW.minus(age).plus(Duration.ofMinutes(30)));
    return signupCode;
  }
}
