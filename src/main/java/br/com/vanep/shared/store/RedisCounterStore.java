package br.com.vanep.shared.store;

import java.time.Duration;
import java.util.List;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

public class RedisCounterStore implements CounterStore {

  static final String KEY_PREFIX = "vanep:";

  // INCR and PEXPIRE in one script so a crash between them never leaves a counter without TTL.
  static final RedisScript<Long> INCREMENT_SCRIPT =
      RedisScript.of(
          """
          local count = redis.call('INCR', KEYS[1])
          if count == 1 or ARGV[2] == '1' then
            redis.call('PEXPIRE', KEYS[1], ARGV[1])
          end
          return count
          """,
          Long.class);

  private final StringRedisTemplate redis;

  public RedisCounterStore(StringRedisTemplate redis) {
    this.redis = redis;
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
    String value = redis.opsForValue().get(KEY_PREFIX + key);
    return value == null ? 0 : Long.parseLong(value);
  }

  @Override
  public void delete(String key) {
    redis.delete(KEY_PREFIX + key);
  }

  private long increment(String key, Duration ttl, boolean refreshExpiry) {
    Long count =
        redis.execute(
            INCREMENT_SCRIPT,
            List.of(KEY_PREFIX + key),
            String.valueOf(ttl.toMillis()),
            refreshExpiry ? "1" : "0");
    if (count == null) {
      throw new IllegalStateException("Redis returned no count for key " + key);
    }
    return count;
  }
}
