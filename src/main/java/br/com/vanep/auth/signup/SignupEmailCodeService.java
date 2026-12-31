package br.com.vanep.auth.signup;

import br.com.vanep.auth.dto.SignupEmailCodeRequestDTO;
import br.com.vanep.auth.dto.SignupEmailCodeResponseDTO;
import br.com.vanep.auth.enums.AuthCodePurpose;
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
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Proves the e-mail of a password sign-up before there is an account to attach the code to. */
@Service
public class SignupEmailCodeService {

  private final SignupEmailCodeRepository signupCodes;
  private final RegistrationService registrationService;
  private final MailService mail;
  private final MessageSource messages;
  private final SecureCodes codes;
  private final AuthCodeIssuePolicy issuePolicy;
  private final RateLimiter addressLimiter;
  private final RateLimiter burstLimiter;
  private final Clock clock;
  private final int maxAttempts;
  private final Duration ttl;

  public SignupEmailCodeService(
      SignupEmailCodeRepository signupCodes,
      RegistrationService registrationService,
      MailService mail,
      MessageSource messages,
      SecureCodes codes,
      AuthCodeIssuePolicy issuePolicy,
      @Qualifier("signupCodeRateLimiter") RateLimiter addressLimiter,
      @Qualifier("signupCodeBurstLimiter") RateLimiter burstLimiter,
      Clock clock,
      @Value("${vanep.auth.code.max-attempts}") int maxAttempts,
      @Value("${vanep.auth.signup-code.ttl-minutes}") long ttlMinutes) {
    this.signupCodes = signupCodes;
    this.registrationService = registrationService;
    this.mail = mail;
    this.messages = messages;
    this.codes = codes;
    this.issuePolicy = issuePolicy;
    this.addressLimiter = addressLimiter;
    this.burstLimiter = burstLimiter;
    this.clock = clock;
    this.maxAttempts = maxAttempts;
    this.ttl = Duration.ofMinutes(ttlMinutes);
  }

  @Transactional
  public SignupEmailCodeResponseDTO send(SignupEmailCodeRequestDTO request, String clientAddress) {
    registrationService.rejectDuplicates(request.email(), request.document(), request.phone());
    String email = normalizeCodeEmail(request.email());
    Instant now = clock.instant();
    rejectBeyondDailyLimit(email, now);
    rejectWithinCooldown(email, now);
    if (!addressLimiter.tryAcquire(clientAddress)) {
      throw ApiProblemException.tooManyRequests("request.rate_limited");
    }
    if (!burstLimiter.tryAcquire(email)) {
      throw cooldownUntil(now.plus(issuePolicy.resendCooldown()));
    }
    String code = codes.generate();
    replaceActiveCode(email, code, now);
    mail.send(
        request.email().trim(),
        message("auth.email.verification.subject"),
        "email/signup-code",
        Map.of("code", code, "ttl", message("auth.email.validity.minutes", ttl.toMinutes())));
    return new SignupEmailCodeResponseDTO(
        ttl.toSeconds(), issuePolicy.resendCooldown().toSeconds());
  }

  /** A wrong code counts as an attempt, so the caller must not roll this back when it refuses. */
  @Transactional
  public boolean consume(String rawEmail, String code) {
    String email = normalizeCodeEmail(rawEmail);
    Instant now = clock.instant();
    Optional<SignupEmailCodeModel> active = signupCodes.lockLatestActive(email, now);
    if (active.isEmpty()) {
      return false;
    }
    SignupEmailCodeModel signupCode = active.get();
    if (!codes.matches(signupCode.getCodeHash(), AuthCodePurpose.SIGNUP_EMAIL, email, code)) {
      registerFailedAttempt(signupCode, now);
      return false;
    }
    signupCode.setConsumedAt(now);
    return true;
  }

  /** Codes inside the daily window stay: they still count towards the daily limit. */
  @Transactional
  public int deleteOld(Instant now) {
    return signupCodes.deleteCreatedBefore(issuePolicy.dailyWindowStart(now));
  }

  void rejectBeyondDailyLimit(String email, Instant now) {
    Instant windowStart = issuePolicy.dailyWindowStart(now);
    if (!issuePolicy.isDailyLimitReached(
        signupCodes.countByEmailAndCreatedAtAfter(email, windowStart))) {
      return;
    }
    Instant oldest =
        signupCodes
            .findFirstByEmailAndCreatedAtAfterOrderByCreatedAtAsc(email, windowStart)
            .map(signupCode -> signupCode.getCreatedAt())
            .orElse(now);
    throw ApiProblemException.tooManyRequests("auth.signup.code.daily_limit")
        .with("retryAfter", issuePolicy.leavesDailyWindowAt(oldest));
  }

  void rejectWithinCooldown(String email, Instant now) {
    signupCodes
        .findFirstByEmailOrderByCreatedAtDesc(email)
        .map(signupCode -> signupCode.getCreatedAt().plus(issuePolicy.resendCooldown()))
        .filter(resendAvailableAt -> now.isBefore(resendAvailableAt))
        .ifPresent(
            resendAvailableAt -> {
              throw cooldownUntil(resendAvailableAt);
            });
  }

  static ApiProblemException cooldownUntil(Instant resendAvailableAt) {
    return ApiProblemException.tooManyRequests("auth.signup.code.cooldown")
        .with("retryAfter", resendAvailableAt);
  }

  void replaceActiveCode(String email, String code, Instant now) {
    signupCodes.consumeAllActive(email, now);
    SignupEmailCodeModel signupCode = new SignupEmailCodeModel();
    signupCode.setEmail(email);
    signupCode.setCodeHash(codes.hmac(AuthCodePurpose.SIGNUP_EMAIL, email, code));
    signupCode.setCreatedAt(now);
    signupCode.setExpiresAt(now.plus(ttl));
    signupCodes.save(signupCode);
  }

  void registerFailedAttempt(SignupEmailCodeModel signupCode, Instant now) {
    signupCode.setFailedAttempts(signupCode.getFailedAttempts() + 1);
    if (signupCode.getFailedAttempts() >= maxAttempts) {
      signupCode.setConsumedAt(now);
    }
  }

  static String normalizeCodeEmail(String rawEmail) {
    return rawEmail.trim().toLowerCase(Locale.ROOT);
  }

  String message(String key, Object... args) {
    return messages.getMessage(key, args, LocaleContextHolder.getLocale());
  }
}
