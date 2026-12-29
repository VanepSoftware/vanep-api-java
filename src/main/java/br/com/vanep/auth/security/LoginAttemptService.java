package br.com.vanep.auth.security;

import br.com.vanep.shared.store.CounterStore;
import java.time.Duration;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class LoginAttemptService {

  private final CounterStore counters;
  private final int maxAttempts;
  private final Duration lockDuration;

  public LoginAttemptService(
      CounterStore counters,
      @Value("${vanep.security.login.max-attempts:5}") int maxAttempts,
      @Value("${vanep.security.login.lock-minutes:15}") long lockMinutes) {
    this.counters = counters;
    this.maxAttempts = maxAttempts;
    this.lockDuration = Duration.ofMinutes(lockMinutes);
  }

  public void loginFailed(String key) {
    if (isBlank(key)) {
      return;
    }
    counters.incrementAndRefreshExpiry(counterKey(key), lockDuration);
  }

  public void loginSucceeded(String key) {
    if (!isBlank(key)) {
      counters.delete(counterKey(key));
    }
  }

  public boolean isBlocked(String key) {
    if (isBlank(key)) {
      return false;
    }
    return counters.findCount(counterKey(key)) >= maxAttempts;
  }

  static String counterKey(String key) {
    return "login-attempts:" + key.trim().toLowerCase(Locale.ROOT);
  }

  static boolean isBlank(String key) {
    return key == null || key.isBlank();
  }
}
