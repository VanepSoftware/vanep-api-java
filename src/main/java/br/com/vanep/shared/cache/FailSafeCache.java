package br.com.vanep.shared.cache;

import br.com.vanep.shared.redis.RedisCircuitBreaker;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.dao.DataAccessException;

// A cache outage must never fail the request: reads become misses and writes are skipped.
public class FailSafeCache {
  private static final Logger log = LoggerFactory.getLogger(FailSafeCache.class);

  private final Cache delegate;
  private final RedisCircuitBreaker circuitBreaker;

  public FailSafeCache(Cache delegate) {
    this(
        delegate,
        new RedisCircuitBreaker(Clock.systemUTC(), RedisCircuitBreaker.DEFAULT_OPEN_DURATION));
  }

  FailSafeCache(Cache delegate, RedisCircuitBreaker circuitBreaker) {
    this.delegate = delegate;
    this.circuitBreaker = circuitBreaker;
  }

  public <T> T find(Object key, Class<T> type) {
    if (!circuitBreaker.allowsRedis()) {
      return null;
    }
    try {
      return delegate.get(key, type);
    } catch (RuntimeException ex) {
      recordFailure("read", key, ex);
      return null;
    }
  }

  public void put(Object key, Object value) {
    if (!circuitBreaker.allowsRedis()) {
      return;
    }
    try {
      delegate.put(key, value);
    } catch (RuntimeException ex) {
      recordFailure("write", key, ex);
    }
  }

  void recordFailure(String operation, Object key, RuntimeException ex) {
    // Only an unreachable store pauses the cache; a bad entry (e.g. stale JSON) is just a miss.
    if (ex instanceof DataAccessException && !circuitBreaker.open()) {
      return;
    }
    log.warn(
        "Cache {} {} failed for key {}: {}", delegate.getName(), operation, key, ex.getMessage());
  }
}
