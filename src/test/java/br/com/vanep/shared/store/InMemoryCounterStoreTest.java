package br.com.vanep.shared.store;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.shared.MutableClock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class InMemoryCounterStoreTest {

  private static final Instant START = Instant.parse("2026-11-29T12:00:00Z");

  private final MutableClock clock = new MutableClock(START);
  private final InMemoryCounterStore store = new InMemoryCounterStore(clock);

  @Test
  void countsIncrementsInsideTheWindow() {
    assertThat(store.incrementInWindow("k", Duration.ofSeconds(60))).isEqualTo(1);
    assertThat(store.incrementInWindow("k", Duration.ofSeconds(60))).isEqualTo(2);
    assertThat(store.findCount("k")).isEqualTo(2);
  }

  @Test
  void fixedWindowIsNotExtendedByLaterIncrements() {
    store.incrementInWindow("k", Duration.ofSeconds(60));
    clock.advance(Duration.ofSeconds(50));
    store.incrementInWindow("k", Duration.ofSeconds(60));
    clock.advance(Duration.ofSeconds(11));

    assertThat(store.findCount("k")).isZero();
    assertThat(store.incrementInWindow("k", Duration.ofSeconds(60))).isEqualTo(1);
  }

  @Test
  void refreshedExpiryRestartsOnEveryIncrement() {
    store.incrementAndRefreshExpiry("k", Duration.ofMinutes(15));
    clock.advance(Duration.ofMinutes(10));
    store.incrementAndRefreshExpiry("k", Duration.ofMinutes(15));
    clock.advance(Duration.ofMinutes(10));

    assertThat(store.findCount("k")).isEqualTo(2);

    clock.advance(Duration.ofMinutes(6));
    assertThat(store.findCount("k")).isZero();
  }

  @Test
  void deleteResetsTheCounter() {
    store.incrementInWindow("k", Duration.ofSeconds(60));
    store.delete("k");
    assertThat(store.findCount("k")).isZero();
  }

  @Test
  void unknownKeyCountsZero() {
    assertThat(store.findCount("missing")).isZero();
  }
}
