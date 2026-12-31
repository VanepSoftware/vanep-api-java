package br.com.vanep.auth.config;

import br.com.vanep.auth.security.RateLimiter;
import br.com.vanep.shared.store.CounterStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AuthRateLimitConfig {
  @Bean("authRateLimiter")
  public RateLimiter authRateLimiter(
      CounterStore counters,
      @Value("${vanep.security.rate-limit.enabled:true}") boolean enabled,
      @Value("${vanep.security.rate-limit.capacity:30}") int capacity,
      @Value("${vanep.security.rate-limit.window-seconds:60}") long windowSeconds) {
    return new RateLimiter(counters, "auth", enabled, capacity, windowSeconds);
  }

  // Apart from the general limit: this route sends e-mail to an address nobody has proven yet.
  @Bean("signupCodeRateLimiter")
  public RateLimiter signupCodeRateLimiter(
      CounterStore counters,
      @Value("${vanep.security.rate-limit.enabled:true}") boolean enabled,
      @Value("${vanep.auth.signup-code.ip-capacity}") int capacity,
      @Value("${vanep.auth.signup-code.ip-window-seconds}") long windowSeconds) {
    return new RateLimiter(counters, "signup-code", enabled, capacity, windowSeconds);
  }

  // Requests that run together do not see each other's code yet, so the limits read from the
  // database let all of them through.
  @Bean("signupCodeBurstLimiter")
  public RateLimiter signupCodeBurstLimiter(
      CounterStore counters, @Value("${vanep.security.rate-limit.enabled:true}") boolean enabled) {
    return new RateLimiter(counters, "signup-code-burst", enabled, 1, 5);
  }
}
