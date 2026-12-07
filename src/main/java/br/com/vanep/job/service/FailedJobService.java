package br.com.vanep.job.service;

import br.com.vanep.job.model.FailedJobModel;
import br.com.vanep.job.model.JobModel;
import br.com.vanep.job.repository.FailedJobRepository;
import br.com.vanep.job.repository.JobRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FailedJobService {

  static final int REPLAY_MAX_ATTEMPTS = 1;

  private final FailedJobRepository failedJobs;
  private final JobRepository jobs;
  private final Clock clock;

  public FailedJobService(FailedJobRepository failedJobs, JobRepository jobs, Clock clock) {
    this.failedJobs = failedJobs;
    this.jobs = jobs;
    this.clock = clock;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void recordFailure(JobModel job, int attempts, String exception, boolean permanent) {
    Instant now = clock.instant();
    FailedJobModel failed =
        failedJobs
            .findByToken(job.getToken())
            .map(
                replayed -> {
                  replayed.setTries(replayed.getTries() + 1);
                  return replayed;
                })
            .orElseGet(() -> newFailedJob(job));
    failed.setPayload(job.getPayload());
    failed.setAttempts(attempts);
    failed.setException(exception);
    failed.setPermanent(failed.isPermanent() || permanent);
    failed.setFailedAt(now);
    failed.setRetryAt(nextRetryAt(job, failed, now));
    failedJobs.save(failed);
  }

  // The delay grows with each failed replay; a permanent failure, an unknown type or an exhausted
  // schedule leaves retry_at null, and the row stays in failed_jobs for manual analysis.
  static @Nullable Instant nextRetryAt(JobModel job, FailedJobModel failed, Instant now) {
    if (failed.isPermanent()) {
      return null;
    }
    return job.findJobType()
        .flatMap(type -> type.replayDelayAfter(failed.getTries()))
        .map(now::plus)
        .orElse(null);
  }

  FailedJobModel newFailedJob(JobModel job) {
    FailedJobModel failed = new FailedJobModel();
    failed.setToken(job.getToken());
    failed.setType(job.getType());
    return failed;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void clearFailure(String token) {
    failedJobs.deleteByToken(token);
  }

  // Only feeds the queue: the normal worker runs the replayed jobs at its own pace, one attempt
  // each, so a large backlog of failures never turns into a burst of work.
  @Transactional
  public int replayFailedJobs(int batchSize) {
    Instant now = clock.instant();
    List<FailedJobModel> due = failedJobs.findDueForRetry(now, Limit.of(batchSize));
    for (FailedJobModel failed : due) {
      jobs.save(replayJob(failed, now));
      failed.setLastTriedAt(now);
      failed.setRetryAt(null);
    }
    return due.size();
  }

  // Manual replay locks failed_jobs before inserting into jobs (same lock order as the rest of
  // the queue), gives the job the full attempt cycle of its type and clears the permanent flag.
  @Transactional
  public Optional<JobModel> replayNow(String token) {
    Instant now = clock.instant();
    return failedJobs
        .lockByToken(token)
        .map(
            failed -> {
              int attempts =
                  failed.findJobType().map(type -> type.maxAttempts()).orElse(REPLAY_MAX_ATTEMPTS);
              JobModel queued = jobs.saveAndFlush(replayJob(failed, now, attempts));
              failed.setPermanent(false);
              failed.setLastTriedAt(now);
              failed.setRetryAt(null);
              failedJobs.save(failed);
              return queued;
            });
  }

  JobModel replayJob(FailedJobModel failed, Instant now) {
    return replayJob(failed, now, REPLAY_MAX_ATTEMPTS);
  }

  JobModel replayJob(FailedJobModel failed, Instant now, int maxAttempts) {
    JobModel job = new JobModel();
    job.setToken(failed.getToken());
    job.setType(failed.getType());
    job.setPayload(failed.getPayload());
    job.setMaxAttempts(maxAttempts);
    job.setRunAt(now);
    return job;
  }
}
