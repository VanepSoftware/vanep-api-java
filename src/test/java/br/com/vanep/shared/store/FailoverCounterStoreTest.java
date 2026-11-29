package br.com.vanep.shared.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import br.com.vanep.shared.MutableClock;
import br.com.vanep.shared.redis.RedisCircuitBreaker;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;

class FailoverCounterStoreTest {

  private static final Duration WINDOW = Duration.ofSeconds(60);

  private final MutableClock clock = new MutableClock(Instant.parse("2026-11-29T12:00:00Z"));
  private final CounterStore redis = mock(CounterStore.class);
  private final InMemoryCounterStore memory = new InMemoryCounterStore(clock);
  private final FailoverCounterStore store =
      new FailoverCounterStore(
          redis, memory, new RedisCircuitBreaker(clock, Duration.ofSeconds(30)));

  @Test
  void usesRedisWhileItIsUp() {
    when(redis.incrementInWindow("k", WINDOW)).thenReturn(7L);

    assertThat(store.incrementInWindow("k", WINDOW)).isEqualTo(7);
    assertThat(memory.findCount("k")).isZero();
  }

  @Test
  void fallsBackToMemoryWhenRedisIsDown() {
    when(redis.incrementAndRefreshExpiry(anyString(), any()))
        .thenThrow(new RedisConnectionFailureException("down"));

    store.incrementAndRefreshExpiry("login", Duration.ofMinutes(15));
    store.incrementAndRefreshExpiry("login", Duration.ofMinutes(15));

    assertThat(store.findCount("login")).isEqualTo(2);
  }

  @Test
  void skipsRedisDuringThePauseAndProbesItAgainAfterwards() {
    when(redis.findCount("k")).thenThrow(new RedisConnectionFailureException("down"));

    store.findCount("k");
    store.findCount("k");
    verify(redis, times(1)).findCount("k");

    clock.advance(Duration.ofSeconds(30));
    store.findCount("k");
    verify(redis, times(2)).findCount("k");
  }

  @Test
  void deleteClearsMemoryEvenWhenRedisIsUp() {
    memory.incrementInWindow("k", WINDOW);

    store.delete("k");

    assertThat(memory.findCount("k")).isZero();
    verify(redis).delete("k");
  }

  @Test
  void deleteStillClearsMemoryWhenRedisIsDown() {
    memory.incrementInWindow("k", WINDOW);
    doThrow(new RedisConnectionFailureException("down")).when(redis).delete("k");

    store.delete("k");

    assertThat(memory.findCount("k")).isZero();
  }

  @Test
  void programmingErrorsAreNotMistakenForAnOutage() {
    when(redis.findCount("k")).thenThrow(new IllegalStateException("bug")).thenReturn(3L);

    assertThatThrownBy(() -> store.findCount("k")).isInstanceOf(IllegalStateException.class);
    assertThat(store.findCount("k")).isEqualTo(3);
  }

  @Test
  void springCreatesTheStoreWhenRedisIsEnabled() {
    new ApplicationContextRunner()
        .withBean(StringRedisTemplate.class, () -> mock(StringRedisTemplate.class))
        .withBean(Clock.class, Clock::systemUTC)
        .withUserConfiguration(FailoverCounterStore.class, InMemoryCounterStore.class)
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).hasSingleBean(CounterStore.class);
              assertThat(context.getBean(CounterStore.class))
                  .isInstanceOf(FailoverCounterStore.class);
            });
  }
}
