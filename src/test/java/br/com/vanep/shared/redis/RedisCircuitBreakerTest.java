package br.com.vanep.shared.redis;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.shared.MutableClock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class RedisCircuitBreakerTest {

  private final MutableClock clock = new MutableClock(Instant.parse("2026-11-29T12:00:00Z"));
  private final RedisCircuitBreaker breaker =
      new RedisCircuitBreaker(clock, Duration.ofSeconds(30));

  @Test
  void allowsRedisUntilOpened() {
    assertThat(breaker.allowsRedis()).isTrue();
  }

  @Test
  void skipsRedisWhileOpenAndRetriesAfterThePause() {
    breaker.open();
    clock.advance(Duration.ofSeconds(29));
    assertThat(breaker.allowsRedis()).isFalse();

    clock.advance(Duration.ofSeconds(1));
    assertThat(breaker.allowsRedis()).isTrue();
  }

  @Test
  void reportsOnlyTheCallThatOpenedTheCircuit() {
    assertThat(breaker.open()).isTrue();
    assertThat(breaker.open()).isFalse();

    clock.advance(Duration.ofSeconds(31));
    assertThat(breaker.open()).isTrue();
  }
}
