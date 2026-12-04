package br.com.vanep.shared.store;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "vanep.redis.enabled", havingValue = "false")
public class InMemoryCounterStore implements CounterStore {

  private static final int MAX_TRACKED_KEYS = 100_000;

  private final Clock clock;
  private final Map<String, Counter> counters = new ConcurrentHashMap<>();

  public InMemoryCounterStore(Clock clock) {
    this.clock = clock;
  }

  @Override
  public long incrementInWindow(String key, Duration window) {
    return increment(key, window, false);
  }

  @Override
  public long incrementAndRefreshExpiry(String key, Duration ttl) {
    return increment(key, ttl, true);
  }

  @Override
  public long findCount(String key) {
    Counter counter = counters.get(key);
    if (counter == null) {
      return 0;
    }
    if (counter.isExpired(clock.instant())) {
      counters.remove(key, counter);
      return 0;
    }
    return counter.count();
  }

  @Override
  public void delete(String key) {
    counters.remove(key);
  }

  private long increment(String key, Duration ttl, boolean refreshExpiry) {
    Instant now = clock.instant();
    purgeExpiredIfTooLarge(now);
    Counter counter =
        counters.compute(
            key,
            (_, current) -> {
              if (current == null || current.isExpired(now)) {
                return new Counter(1, now.plus(ttl));
              }
              Instant expiresAt = refreshExpiry ? now.plus(ttl) : current.expiresAt();
              return new Counter(current.count() + 1, expiresAt);
            });
    return counter.count();
  }

  private void purgeExpiredIfTooLarge(Instant now) {
    if (counters.size() > MAX_TRACKED_KEYS) {
      counters.values().removeIf(counter -> counter.isExpired(now));
    }
  }

  private record Counter(long count, Instant expiresAt) {
    boolean isExpired(Instant now) {
      return now.isAfter(expiresAt);
    }
  }
}
