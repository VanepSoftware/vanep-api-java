package br.com.vanep.shared.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import br.com.vanep.shared.MutableClock;
import br.com.vanep.shared.redis.RedisCircuitBreaker;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.cache.Cache;
import org.springframework.cache.concurrent.ConcurrentMapCache;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.serializer.SerializationException;

class FailSafeCacheTest {

  @Test
  void returnsWhatWasPut() {
    FailSafeCache cache = new FailSafeCache(new ConcurrentMapCache("test"));

    cache.put("k", "v");

    assertThat(cache.find("k", String.class)).isEqualTo("v");
  }

  @Test
  void readFailureIsAMiss() {
    Cache broken = mock(Cache.class);
    when(broken.get(any(), ArgumentMatchers.<Class<?>>any()))
        .thenThrow(new RedisConnectionFailureException("down"));

    assertThat(new FailSafeCache(broken).find("k", String.class)).isNull();
  }

  @Test
  void writeFailureIsSkipped() {
    Cache broken = mock(Cache.class);
    doThrow(new RedisConnectionFailureException("down")).when(broken).put(any(), any());

    assertThatCode(() -> new FailSafeCache(broken).put("k", "v")).doesNotThrowAnyException();
  }

  @Test
  void skipsTheCacheForAWhileAfterAnOutage() {
    MutableClock clock = new MutableClock(Instant.parse("2026-11-29T12:00:00Z"));
    Cache broken = mock(Cache.class);
    when(broken.get(any(), ArgumentMatchers.<Class<?>>any()))
        .thenThrow(new RedisConnectionFailureException("down"));
    FailSafeCache cache =
        new FailSafeCache(broken, new RedisCircuitBreaker(clock, Duration.ofSeconds(30)));

    cache.find("k", String.class);
    cache.find("k", String.class);
    cache.put("k", "v");
    verify(broken, times(1)).get(any(), ArgumentMatchers.<Class<?>>any());
    verify(broken, never()).put(any(), any());

    clock.advance(Duration.ofSeconds(30));
    cache.find("k", String.class);
    verify(broken, times(2)).get(any(), ArgumentMatchers.<Class<?>>any());
  }

  @Test
  void unreadableEntryIsAMissWithoutPausingTheCache() {
    Cache cache = mock(Cache.class);
    when(cache.get(any(), ArgumentMatchers.<Class<String>>any()))
        .thenThrow(new SerializationException("stale json"))
        .thenReturn("v");
    FailSafeCache failSafe = new FailSafeCache(cache);

    assertThat(failSafe.find("k", String.class)).isNull();
    assertThat(failSafe.find("k", String.class)).isEqualTo("v");
  }
}
