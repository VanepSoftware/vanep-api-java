package br.com.vanep.job.service;

import br.com.vanep.job.enums.JobQueue;
import br.com.vanep.job.enums.JobStatus;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.event.JobEvent;
import br.com.vanep.job.handler.PermanentJobFailureException;
import br.com.vanep.job.model.JobModel;
import br.com.vanep.job.repository.JobRepository;
import java.io.PrintWriter;
import java.io.Serial;
import java.io.StringWriter;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Service
public class JobService {

  private static final TypeReference<Map<String, Object>> PAYLOAD_MAP = new TypeReference<>() {};
  private static final List<String> SIGNATURE_TYPES = JobType.namesIn(JobQueue.SIGNATURE);

  private final JobRepository jobs;
  private final FailedJobService failedJobs;
  private final JsonMapper jsonMapper;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  public JobService(
      JobRepository jobs,
      FailedJobService failedJobs,
      JsonMapper jsonMapper,
      ApplicationEventPublisher events,
      Clock clock) {
    this.jobs = jobs;
    this.failedJobs = failedJobs;
    this.jsonMapper = jsonMapper;
    this.events = events;
    this.clock = clock;
  }

  // MANDATORY: a job must commit or roll back with the change that asked for it.
  @Transactional(propagation = Propagation.MANDATORY)
  public JobModel enqueue(JobType type, Object payload) {
    return enqueue(type, payload, clock.instant());
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public JobModel enqueue(JobType type, Object payload, Instant runAt) {
    JobModel job = new JobModel();
    job.setType(type);
    job.setPayload(toPayloadMap(payload));
    job.setMaxAttempts(type.maxAttempts());
    job.setRunAt(runAt);
    return jobs.save(job);
  }

  @Transactional(readOnly = true)
  public boolean isQueued(String token) {
    return jobs.existsByToken(token);
  }

  Map<String, Object> toPayloadMap(Object payload) {
    return jsonMapper.convertValue(payload, PAYLOAD_MAP);
  }

  public <T> T readPayload(JobModel job, Class<T> payloadType) {
    try {
      return jsonMapper.convertValue(job.getPayload(), payloadType);
    } catch (JacksonException unreadable) {
      throw new PermanentJobFailureException(
          "Payload of job %s is not a %s".formatted(job.getToken(), payloadType.getSimpleName()),
          unreadable);
    }
  }

  @Transactional
  public List<JobModel> claimDueJobs(JobQueue queue, String workerId, int batchSize) {
    Instant now = clock.instant();
    List<JobModel> due =
        jobs.findDueForClaim(
            now, queue == JobQueue.SIGNATURE, SIGNATURE_TYPES, Limit.of(batchSize));
    for (JobModel job : due) {
      job.setStatus(JobStatus.PROCESSING);
      job.setLockedAt(now);
      job.setLockedBy(workerId);
    }
    return due;
  }

  @Transactional
  public void completeJob(Long jobId) {
    jobs.findById(jobId)
        .ifPresent(
            job -> {
              failedJobs.clearFailure(job.getToken());
              jobs.delete(job);
            });
  }

  @Transactional
  public void registerFailedAttempt(
      Long jobId, Throwable failure, @Nullable Object replacementPayload) {
    jobs.findById(jobId).ifPresent(job -> registerFailedAttempt(job, failure, replacementPayload));
  }

  void registerFailedAttempt(JobModel job, Throwable failure, @Nullable Object replacementPayload) {
    int attempts = job.getAttempts() + 1;
    if (replacementPayload != null) {
      job.setPayload(toPayloadMap(replacementPayload));
    }
    Optional<JobType> type = job.findJobType();
    if (type.isEmpty()) {
      moveToFailedJobs(job, attempts, failure, true);
      return;
    }
    if (attempts >= job.getMaxAttempts()) {
      moveToFailedJobs(job, attempts, failure, false);
      return;
    }
    job.setAttempts(attempts);
    job.setLastError(failure.toString());
    job.setStatus(JobStatus.PENDING);
    job.setLockedAt(null);
    job.setLockedBy(null);
    job.setRunAt(clock.instant().plus(type.get().backoffAfter(attempts)));
  }

  @Transactional
  public void failPermanently(Long jobId, Throwable failure) {
    jobs.findById(jobId)
        .ifPresent(job -> moveToFailedJobs(job, job.getAttempts() + 1, failure, true));
  }

  void moveToFailedJobs(JobModel job, int attempts, Throwable failure, boolean permanent) {
    failedJobs.recordFailure(job, attempts, describe(failure), permanent);
    jobs.delete(job);
    events.publishEvent(
        new JobEvent.GaveUp(job.getType(), job.getToken(), job.getPayload(), failure, permanent));
  }

  // A crashed worker leaves its jobs PROCESSING; counting that as an attempt keeps a job that
  // kills the worker from looping forever. Each queue recovers only its own: the other cycle may
  // still be running a batch that outlived the timeout, and running it again could create a second
  // signature document.
  @Transactional
  public int recoverStuckJobs(JobQueue queue, Duration lockTimeout, int batchSize) {
    Instant cutoff = clock.instant().minus(lockTimeout);
    List<JobModel> stuck =
        jobs.findStuck(cutoff, queue == JobQueue.SIGNATURE, SIGNATURE_TYPES, Limit.of(batchSize));
    for (JobModel job : stuck) {
      registerFailedAttempt(job, new StuckJobException(job, lockTimeout), null);
    }
    return stuck.size();
  }

  static String describe(Throwable failure) {
    StringWriter trace = new StringWriter();
    failure.printStackTrace(new PrintWriter(trace));
    return trace.toString();
  }

  static class StuckJobException extends RuntimeException {

    @Serial private static final long serialVersionUID = 1L;

    StuckJobException(JobModel job, Duration lockTimeout) {
      super(
          "Job %s stayed PROCESSING on %s for more than %s"
              .formatted(job.getToken(), job.getLockedBy(), lockTimeout));
    }
  }
}
