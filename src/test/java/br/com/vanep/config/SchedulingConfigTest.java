package br.com.vanep.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import br.com.vanep.assistant.service.AssistantInviteService;
import br.com.vanep.auth.signup.SignupEmailCodeService;
import br.com.vanep.contract.service.ContractTermService;
import br.com.vanep.contractsignature.service.SignatureSweepScheduler;
import br.com.vanep.contractsignature.service.SignatureSweepService;
import br.com.vanep.proposal.service.ProposalService;
import br.com.vanep.servicerequest.service.ServiceRequestService;
import br.com.vanep.shared.service.ExpirySweepService;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;

class SchedulingConfigTest {

  private final ApplicationContextRunner context =
      new ApplicationContextRunner()
          .withInitializer(
              started ->
                  started
                      .getBeanFactory()
                      .setConversionService(ApplicationConversionService.getSharedInstance()))
          .withUserConfiguration(
              SchedulingConfig.class, ExpirySweepService.class, SignatureSweepScheduler.class)
          .withBean(Clock.class, Clock::systemUTC)
          .withBean(ProposalService.class, () -> mock(ProposalService.class))
          .withBean(ServiceRequestService.class, () -> mock(ServiceRequestService.class))
          .withBean(ContractTermService.class, () -> mock(ContractTermService.class))
          .withBean(AssistantInviteService.class, () -> mock(AssistantInviteService.class))
          .withBean(SignupEmailCodeService.class, () -> mock(SignupEmailCodeService.class))
          .withBean(SignatureSweepService.class, () -> mock(SignatureSweepService.class))
          .withPropertyValues(
              "vanep.expiry-sweep.interval=PT1M",
              "vanep.expiry-sweep.batch-size=200",
              "vanep.signature.sweep-limit=5",
              "vanep.signature.sweep-interval=PT1M");

  @Test
  void schedulingStaysOnWhenTheExpirySweepIsOff() {
    context
        .withPropertyValues("vanep.expiry-sweep.enabled=false")
        .run(
            started -> {
              assertThat(started).hasSingleBean(ThreadPoolTaskScheduler.class);
              assertThat(started).doesNotHaveBean(ExpirySweepService.class);
              assertThat(started).doesNotHaveBean(SignatureSweepScheduler.class);
            });
  }

  @Test
  void theExpirySweepRunsOnlyWhenItsOwnSwitchIsOn() {
    context
        .withPropertyValues(
            "vanep.expiry-sweep.enabled=true", "vanep.signature.sweep-interval=PT2M")
        .run(
            started -> {
              assertThat(started).hasSingleBean(ExpirySweepService.class);
              assertThat(started).hasSingleBean(SignatureSweepScheduler.class);
              ScheduledTaskHolder holder = started.getBean(ScheduledTaskHolder.class);
              assertThat(holder.getScheduledTasks())
                  .extracting(task -> task.getTask())
                  .filteredOn(FixedDelayTask.class::isInstance)
                  .map(task -> (FixedDelayTask) task)
                  .extracting(FixedDelayTask::getIntervalDuration)
                  .containsExactlyInAnyOrder(Duration.ofMinutes(1), Duration.ofMinutes(2));
            });
  }

  @Test
  void theSchedulerHasOneThreadPerScheduledTask() {
    context
        .withPropertyValues("vanep.expiry-sweep.enabled=false")
        .run(
            started ->
                assertThat(
                        started
                            .getBean(ThreadPoolTaskScheduler.class)
                            .getScheduledThreadPoolExecutor()
                            .getCorePoolSize())
                    .isEqualTo(5));
  }

  @Test
  void closingTheContextLetsTheRunningTaskFinish() throws InterruptedException {
    CountDownLatch running = new CountDownLatch(1);
    AtomicBoolean finished = new AtomicBoolean();
    AtomicBoolean interrupted = new AtomicBoolean();

    context
        .withPropertyValues("vanep.expiry-sweep.enabled=false")
        .run(
            started -> {
              started
                  .getBean(ThreadPoolTaskScheduler.class)
                  .execute(
                      () -> {
                        running.countDown();
                        try {
                          Thread.sleep(500);
                          finished.set(true);
                        } catch (InterruptedException stopped) {
                          interrupted.set(true);
                          Thread.currentThread().interrupt();
                        }
                      });
              assertThat(running.await(5, TimeUnit.SECONDS)).isTrue();
            });

    assertThat(interrupted).isFalse();
    assertThat(finished).isTrue();
  }
}
