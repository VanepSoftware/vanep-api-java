package br.com.vanep.shared.redis;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

// After a Redis failure, callers skip Redis for a while instead of paying the connection
// timeout on every request; the first call after the pause probes Redis again.
public class RedisCircuitBreaker {

  public static final Duration DEFAULT_OPEN_DURATION = Duration.ofSeconds(30);

  private final Clock clock;
  private final Duration openDuration;
  private final AtomicReference<Instant> openUntil = new AtomicReference<>(Instant.MIN);

  public RedisCircuitBreaker(Clock clock, Duration openDuration) {
    this.clock = clock;
    this.openDuration = openDuration;
  }

  public boolean allowsRedis() {
    return !clock.instant().isBefore(openUntil.get());
  }

  /** Returns true only for the call that opened the circuit, so the outage is logged once. */
  public boolean open() {
    Instant now = clock.instant();
    Instant previous = openUntil.getAndSet(now.plus(openDuration));
    return !now.isBefore(previous);
  }
}
