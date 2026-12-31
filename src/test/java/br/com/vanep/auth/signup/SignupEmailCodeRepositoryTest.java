package br.com.vanep.auth.signup;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.auth.signup.model.SignupEmailCodeModel;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class SignupEmailCodeRepositoryTest {

  private static final String EMAIL = "ana@vanep.com";
  private static final Instant NOW = Instant.parse("2026-12-31T12:00:00Z");
  private static final Instant DAY_AGO = NOW.minus(Duration.ofHours(24));

  @Autowired private SignupEmailCodeRepository signupCodes;

  @Test
  void countsAndFindsTheOldestCodeOfTheEmailInsideTheWindow() {
    persistCode(EMAIL, Duration.ofHours(25));
    SignupEmailCodeModel oldestInWindow = persistCode(EMAIL, Duration.ofHours(20));
    persistCode(EMAIL, Duration.ofHours(1));
    persistCode("bia@vanep.com", Duration.ofHours(2));

    assertThat(signupCodes.countByEmailAndCreatedAtAfter(EMAIL, DAY_AGO)).isEqualTo(2);
    assertThat(signupCodes.findFirstByEmailAndCreatedAtAfterOrderByCreatedAtAsc(EMAIL, DAY_AGO))
        .contains(oldestInWindow);
  }

  @Test
  void locksOnlyTheLatestCodeStillActive() {
    SignupEmailCodeModel active = persistCode(EMAIL, Duration.ofMinutes(5));
    SignupEmailCodeModel consumed = persistCode(EMAIL, Duration.ofMinutes(2));
    consumed.setConsumedAt(NOW);
    signupCodes.saveAndFlush(consumed);

    assertThat(signupCodes.lockLatestActive(EMAIL, NOW)).contains(active);
    assertThat(signupCodes.lockLatestActive(EMAIL, NOW.plus(Duration.ofHours(1)))).isEmpty();
    assertThat(signupCodes.lockLatestActive("bia@vanep.com", NOW)).isEmpty();
  }

  @Test
  void deletesOnlyCodesCreatedBeforeTheLimit() {
    persistCode(EMAIL, Duration.ofHours(25));
    SignupEmailCodeModel recent = persistCode(EMAIL, Duration.ofHours(1));

    int deleted = signupCodes.deleteCreatedBefore(DAY_AGO);

    assertThat(deleted).isEqualTo(1);
    assertThat(signupCodes.findAll()).containsExactly(recent);
  }

  private SignupEmailCodeModel persistCode(String email, Duration age) {
    SignupEmailCodeModel code = new SignupEmailCodeModel();
    code.setEmail(email);
    code.setCodeHash("hash");
    code.setCreatedAt(NOW.minus(age));
    code.setExpiresAt(NOW.minus(age).plus(Duration.ofMinutes(30)));
    return signupCodes.saveAndFlush(code);
  }
}
