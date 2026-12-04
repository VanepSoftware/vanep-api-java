package br.com.vanep.contractsignature.service;

import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// Apart from the expiry sweep: an overdue contract asks Autentique before it is cancelled, so a
// slow provider delays only this sweep. Same switch, so it runs on the same single instance.
@Component
@ConditionalOnProperty(name = "vanep.expiry-sweep.enabled", havingValue = "true")
public class SignatureSweepScheduler {

  private static final Logger log = LoggerFactory.getLogger(SignatureSweepScheduler.class);

  private final SignatureSweepService signatures;
  private final Clock clock;
  private final int limit;

  public SignatureSweepScheduler(
      SignatureSweepService signatures,
      Clock clock,
      @Value("${vanep.signature.sweep-limit}") int limit) {
    this.signatures = signatures;
    this.clock = clock;
    this.limit = limit;
  }

  @Scheduled(fixedDelayString = "${vanep.signature.sweep-interval}")
  public void sweep() {
    int expired = signatures.sweepAwaiting(clock.instant(), limit);
    if (expired > 0) {
      log.info("Signature sweep: {} contracts expired without a signature.", expired);
    }
  }
}
