package br.com.vanep.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;

@Configuration
@EnableScheduling
public class SchedulingConfig implements SchedulingConfigurer {

  // One thread per @Scheduled task (general jobs, signature jobs, failed-job replayer, expiry
  // sweep and signature sweep) when all run in the same JVM. An idle thread costs next to nothing.
  static final int POOL_SIZE = 5;

  // Without its own scheduler, @Scheduled takes the STOMP broker's, the only TaskScheduler in the
  // context, and shares its threads with the chat heartbeats.
  //
  // Graceful shutdown comes from the context lifecycle: stopping the scheduler waits for the
  // running job batches (up to spring.lifecycle.timeout-per-shutdown-phase). Turning on
  // waitForTasksToCompleteOnShutdown as well would await threads parked by that stop and hold
  // every shutdown for the whole timeout.
  @Bean
  public ThreadPoolTaskScheduler schedulingTaskScheduler() {
    ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
    scheduler.setPoolSize(POOL_SIZE);
    scheduler.setThreadNamePrefix("scheduling-");
    return scheduler;
  }

  @Override
  public void configureTasks(ScheduledTaskRegistrar registrar) {
    registrar.setTaskScheduler(schedulingTaskScheduler());
  }
}
