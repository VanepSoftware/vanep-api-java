package br.com.vanep.auth.security;

import br.com.vanep.shared.store.CounterStore;
import java.time.Duration;

public class RateLimiter {

  private final CounterStore counters;
  private final String name;
  private final boolean enabled;
  private final int capacity;
  private final Duration window;

  public RateLimiter(
      CounterStore counters, String name, boolean enabled, int capacity, long windowSeconds) {
    this.counters = counters;
    this.name = name;
    this.enabled = enabled;
    this.capacity = capacity;
    this.window = Duration.ofSeconds(windowSeconds);
  }

  public boolean tryAcquire(String key) {
    if (!enabled) {
      return true;
    }
    return counters.incrementInWindow("rate-limit:" + name + ":" + key, window) <= capacity;
  }
}
