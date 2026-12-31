package br.com.vanep.job.enums;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

public enum JobType {
  // In-queue retries cover a flaky FCM call; after that, a replay every 2 h, five times.
  SEND_PUSH(
      JobQueue.GENERAL,
      5,
      Duration.ofSeconds(10),
      Duration.ofMinutes(2),
      List.of(
          Duration.ofHours(2),
          Duration.ofHours(2),
          Duration.ofHours(2),
          Duration.ofHours(2),
          Duration.ofHours(2))),
  // No in-queue retry: the first failure goes to failed_jobs, which retries it three times.
  SEND_EMAIL(
      JobQueue.GENERAL,
      1,
      Duration.ZERO,
      Duration.ZERO,
      List.of(Duration.ofMinutes(15), Duration.ofHours(1), Duration.ofHours(6))),
  // Quick in-queue retries cover a brief storage hiccup; after that, failed_jobs replays up to a
  // day while marking the contract document FAILED.
  GENERATE_CONTRACT_PDF(
      JobQueue.GENERAL,
      3,
      Duration.ofSeconds(5),
      Duration.ofMinutes(1),
      List.of(
          Duration.ofMinutes(10), Duration.ofHours(1), Duration.ofHours(6), Duration.ofHours(24))),
  // The first retry waits for a document whose creation answer was lost to show up in the
  // provider's list, so it is found instead of created twice.
  SEND_CONTRACT_FOR_SIGNATURE(
      JobQueue.SIGNATURE,
      5,
      Duration.ofSeconds(30),
      Duration.ofMinutes(2),
      List.of(Duration.ofMinutes(15), Duration.ofHours(1), Duration.ofHours(6))),
  RECONCILE_CONTRACT_SIGNATURE(
      JobQueue.SIGNATURE,
      5,
      Duration.ofSeconds(10),
      Duration.ofMinutes(2),
      List.of(Duration.ofMinutes(15), Duration.ofHours(1), Duration.ofHours(6))),
  CANCEL_SIGNATURE_DOCUMENT(
      JobQueue.SIGNATURE,
      5,
      Duration.ofSeconds(10),
      Duration.ofMinutes(2),
      List.of(Duration.ofMinutes(15), Duration.ofHours(1))),
  RETIRE_COMPETING_NEGOTIATIONS(
      JobQueue.GENERAL,
      5,
      Duration.ofSeconds(10),
      Duration.ofMinutes(2),
      List.of(Duration.ofMinutes(15), Duration.ofHours(1), Duration.ofHours(6))),
  REMIND_DEADLINE(
      JobQueue.GENERAL,
      5,
      Duration.ofSeconds(10),
      Duration.ofMinutes(2),
      List.of(Duration.ofMinutes(15), Duration.ofHours(1), Duration.ofHours(6)));

  private static final int MAX_DOUBLINGS = 30;

  private final JobQueue queue;
  private final int maxAttempts;
  private final Duration backoffBase;
  private final Duration backoffMax;
  private final List<Duration> replayDelays;

  JobType(
      JobQueue queue,
      int maxAttempts,
      Duration backoffBase,
      Duration backoffMax,
      List<Duration> replayDelays) {
    this.queue = queue;
    this.maxAttempts = maxAttempts;
    this.backoffBase = backoffBase;
    this.backoffMax = backoffMax;
    this.replayDelays = replayDelays;
  }

  public int maxAttempts() {
    return maxAttempts;
  }

  public Duration backoffAfter(int failedAttempts) {
    int doublings = Math.clamp(failedAttempts - 1L, 0, MAX_DOUBLINGS);
    Duration delay = backoffBase.multipliedBy(1L << doublings);
    return delay.compareTo(backoffMax) > 0 ? backoffMax : delay;
  }

  // How long a failed job waits in failed_jobs before going back to the queue, given how many
  // replays already failed; empty once the schedule is exhausted.
  public Optional<Duration> replayDelayAfter(int failedReplays) {
    if (failedReplays < 0 || failedReplays >= replayDelays.size()) {
      return Optional.empty();
    }
    return Optional.of(replayDelays.get(failedReplays));
  }

  public static List<String> namesIn(JobQueue queue) {
    return Arrays.stream(values())
        .filter(jobType -> jobType.queue == queue)
        .map(jobType -> jobType.name())
        .toList();
  }

  public static Optional<JobType> fromName(String name) {
    return Arrays.stream(values()).filter(jobType -> jobType.name().equals(name)).findFirst();
  }
}
