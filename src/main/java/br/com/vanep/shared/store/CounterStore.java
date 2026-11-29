package br.com.vanep.shared.store;

import java.time.Duration;

public interface CounterStore {

  /** Fixed window: the expiry is set by the first increment and is not pushed forward. */
  long incrementInWindow(String key, Duration window);

  /** Sliding expiry: every increment restarts the time to live. */
  long incrementAndRefreshExpiry(String key, Duration ttl);

  long findCount(String key);

  void delete(String key);
}
