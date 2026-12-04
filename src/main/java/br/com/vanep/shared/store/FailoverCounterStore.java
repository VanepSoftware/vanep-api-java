package br.com.vanep.shared.store;

import br.com.vanep.shared.redis.RedisCircuitBreaker;
import java.time.Clock;
import java.time.Duration;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

// Redis is the shared store; while it is unreachable the counters live in this instance's
// memory, so login and rate limits keep working (per instance) instead of failing.
@Component
@ConditionalOnProperty(name = "vanep.redis.enabled", havingValue = "true", matchIfMissing = true)
public class FailoverCounterStore implements CounterStore {
  private static final Logger log = LoggerFactory.getLogger(FailoverCounterStore.class);

  private final CounterStore redis;
  private final CounterStore memory;
  private final RedisCircuitBreaker circuitBreaker;

  @Autowired
  public FailoverCounterStore(StringRedisTemplate redisTemplate, Clock clock) {
    this(
        new RedisCounterStore(redisTemplate),
        new InMemoryCounterStore(clock),
        new RedisCircuitBreaker(clock, RedisCircuitBreaker.DEFAULT_OPEN_DURATION));
  }

  FailoverCounterStore(
      CounterStore redis, CounterStore memory, RedisCircuitBreaker circuitBreaker) {
    this.redis = redis;
    this.memory = memory;
    this.circuitBreaker = circuitBreaker;
  }

  @Override
  public long incrementInWindow(String key, Duration window) {
    return callWithFailover(store -> store.incrementInWindow(key, window));
  }

  @Override
  public long incrementAndRefreshExpiry(String key, Duration ttl) {
    return callWithFailover(store -> store.incrementAndRefreshExpiry(key, ttl));
  }

  @Override
  public long findCount(String key) {
    return callWithFailover(store -> store.findCount(key));
  }

  @Override
  public void delete(String key) {
    memory.delete(key);
    callWithFailover(
        store -> {
          store.delete(key);
          return 0L;
        });
  }

  long callWithFailover(Function<CounterStore, Long> operation) {
    if (circuitBreaker.allowsRedis()) {
      try {
        return operation.apply(redis);
      } catch (DataAccessException ex) {
        if (circuitBreaker.open()) {
          log.warn("Redis unavailable, counters fall back to memory: {}", ex.getMessage());
        }
      }
    }
    return operation.apply(memory);
  }
}
