package br.com.vanep.shared.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

@ExtendWith(MockitoExtension.class)
class RedisCounterStoreTest {

  @Mock private StringRedisTemplate redis;
  @Mock private ValueOperations<String, String> values;

  @Test
  void fixedWindowIncrementSetsExpiryOnlyOnFirstHit() {
    when(redis.execute(
            RedisCounterStore.INCREMENT_SCRIPT, List.of("vanep:rate-limit:k"), "60000", "0"))
        .thenReturn(3L);

    long count =
        new RedisCounterStore(redis).incrementInWindow("rate-limit:k", Duration.ofSeconds(60));

    assertThat(count).isEqualTo(3);
  }

  @Test
  void refreshedIncrementAsksTheScriptToResetTheExpiry() {
    when(redis.execute(RedisCounterStore.INCREMENT_SCRIPT, List.of("vanep:login:k"), "900000", "1"))
        .thenReturn(1L);

    long count =
        new RedisCounterStore(redis).incrementAndRefreshExpiry("login:k", Duration.ofMinutes(15));

    assertThat(count).isEqualTo(1);
  }

  @Test
  void findCountReadsThePrefixedKey() {
    when(redis.opsForValue()).thenReturn(values);
    when(values.get("vanep:login:k")).thenReturn("4");

    assertThat(new RedisCounterStore(redis).findCount("login:k")).isEqualTo(4);
  }

  @Test
  void findCountIsZeroWhenTheKeyIsMissing() {
    when(redis.opsForValue()).thenReturn(values);

    assertThat(new RedisCounterStore(redis).findCount("login:k")).isZero();
  }

  @Test
  void deleteRemovesThePrefixedKey() {
    new RedisCounterStore(redis).delete("login:k");

    verify(redis).delete("vanep:login:k");
  }

  @Test
  void redisOutagePropagatesSoCallersFailClosed() {
    when(redis.execute(
            ArgumentMatchers.<RedisScript<Long>>any(), anyList(), anyString(), anyString()))
        .thenThrow(new RedisConnectionFailureException("down"));

    RedisCounterStore store = new RedisCounterStore(redis);

    assertThatThrownBy(() -> store.incrementInWindow("k", Duration.ofSeconds(60)))
        .isInstanceOf(RedisConnectionFailureException.class);
  }
}
