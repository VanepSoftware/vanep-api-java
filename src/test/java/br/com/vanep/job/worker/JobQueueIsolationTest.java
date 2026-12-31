package br.com.vanep.job.worker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import br.com.vanep.config.SchedulingConfig;
import br.com.vanep.job.enums.JobStatus;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.handler.JobHandler;
import br.com.vanep.job.handler.JobHandlerRegistry;
import br.com.vanep.job.model.JobModel;
import br.com.vanep.job.repository.JobRepository;
import br.com.vanep.job.service.JobService;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
@ActiveProfiles("test")
@Sql(scripts = "/db/clean.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_METHOD)
class JobQueueIsolationTest {

  @Autowired private JobService jobService;
  @Autowired private JobRepository jobs;
  @Autowired private TransactionTemplate transaction;

  private final CountDownLatch providerCalled = new CountDownLatch(1);
  private final CountDownLatch providerAnswers = new CountDownLatch(1);
  private final AtomicInteger providerCalls = new AtomicInteger();
  private final AtomicInteger sentEmails = new AtomicInteger();

  @AfterEach
  void releaseTheProvider() {
    providerAnswers.countDown();
  }

  @Test
  void aProviderThatDoesNotAnswerNeitherDelaysAnEmailNorRunsItsJobTwice() {
    JobModel signature = enqueue(JobType.SEND_CONTRACT_FOR_SIGNATURE);

    runScheduledWorker(
        () -> {
          assertThat(providerCalled.await(10, TimeUnit.SECONDS)).isTrue();
          moveLockPastTheTimeout(signature);

          enqueue(JobType.SEND_EMAIL);

          await().atMost(Duration.ofSeconds(5)).until(() -> sentEmails.get() == 1);
          JobModel running = jobs.findById(signature.getId()).orElseThrow();
          assertThat(running.getStatus()).isEqualTo(JobStatus.PROCESSING);
          assertThat(running.getAttempts()).isZero();

          providerAnswers.countDown();
          await().atMost(Duration.ofSeconds(5)).until(() -> jobs.count() == 0);
          assertThat(providerCalls).hasValue(1);
        });
  }

  @Test
  void signatureJobsStillRunOneAtATime() {
    enqueue(JobType.SEND_CONTRACT_FOR_SIGNATURE);
    enqueue(JobType.SEND_CONTRACT_FOR_SIGNATURE);

    runScheduledWorker(
        () -> {
          assertThat(providerCalled.await(10, TimeUnit.SECONDS)).isTrue();
          await()
              .during(Duration.ofMillis(300))
              .atMost(Duration.ofSeconds(2))
              .until(() -> providerCalls.get() == 1);

          providerAnswers.countDown();
          await().atMost(Duration.ofSeconds(5)).until(() -> jobs.count() == 0);
          assertThat(providerCalls).hasValue(2);
        });
  }

  private void runScheduledWorker(ThrowingScenario scenario) {
    JobHandlerRegistry handlers =
        new JobHandlerRegistry(
            List.of(
                handler(JobType.SEND_CONTRACT_FOR_SIGNATURE, this::waitForTheProvider),
                handler(JobType.SEND_EMAIL, sentEmails::incrementAndGet)));
    new ApplicationContextRunner()
        .withInitializer(
            started ->
                started
                    .getBeanFactory()
                    .setConversionService(ApplicationConversionService.getSharedInstance()))
        .withUserConfiguration(SchedulingConfig.class, JobWorker.class)
        .withBean(JobService.class, () -> jobService)
        .withBean(JobHandlerRegistry.class, () -> handlers)
        .withBean(TransactionTemplate.class, () -> transaction)
        .withPropertyValues(
            "vanep.worker.enabled=true",
            "vanep.worker.poll-interval=PT0.05S",
            "vanep.worker.batch-size=20",
            "vanep.worker.lock-timeout=PT5M")
        .run(started -> scenario.run());
  }

  private void waitForTheProvider() {
    providerCalls.incrementAndGet();
    providerCalled.countDown();
    try {
      providerAnswers.await(30, TimeUnit.SECONDS);
    } catch (InterruptedException stopped) {
      Thread.currentThread().interrupt();
    }
  }

  private void moveLockPastTheTimeout(JobModel job) {
    transaction.executeWithoutResult(
        status ->
            jobs.findById(job.getId())
                .orElseThrow()
                .setLockedAt(Instant.now().minus(Duration.ofMinutes(10))));
  }

  private JobModel enqueue(JobType type) {
    return transaction.execute(status -> jobService.enqueue(type, Map.of()));
  }

  @SuppressWarnings("rawtypes")
  private static JobHandler<Map> handler(JobType type, Runnable action) {
    return new JobHandler<>() {
      @Override
      public JobType type() {
        return type;
      }

      @Override
      public Class<Map> payloadType() {
        return Map.class;
      }

      @Override
      public boolean transactional() {
        return false;
      }

      @Override
      public void perform(Map payload) {
        action.run();
      }
    };
  }

  @FunctionalInterface
  interface ThrowingScenario {
    void run() throws Exception;
  }
}
