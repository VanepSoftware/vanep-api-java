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
}
