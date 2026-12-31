package br.com.vanep.job.enums;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class JobTypeTest {

  @Test
  void onlyTheJobsThatCallTheSignatureProviderUseItsQueue() {
    assertThat(JobType.namesIn(JobQueue.SIGNATURE))
        .containsExactlyInAnyOrder(
            "SEND_CONTRACT_FOR_SIGNATURE",
            "RECONCILE_CONTRACT_SIGNATURE",
            "CANCEL_SIGNATURE_DOCUMENT");
  }

  @Test
  void thePushBackoffDoublesFromTenSeconds() {
    assertThat(JobType.SEND_PUSH.backoffAfter(1)).isEqualTo(Duration.ofSeconds(10));
    assertThat(JobType.SEND_PUSH.backoffAfter(2)).isEqualTo(Duration.ofSeconds(20));
    assertThat(JobType.SEND_PUSH.backoffAfter(3)).isEqualTo(Duration.ofSeconds(40));
    assertThat(JobType.SEND_PUSH.backoffAfter(4)).isEqualTo(Duration.ofSeconds(80));
  }

  @Test
  void thePushBackoffIsCappedAtTwoMinutes() {
    assertThat(JobType.SEND_PUSH.backoffAfter(5)).isEqualTo(Duration.ofMinutes(2));
    assertThat(JobType.SEND_PUSH.backoffAfter(1000)).isEqualTo(Duration.ofMinutes(2));
  }

  @Test
  void anEmailHasASingleAttemptInTheQueue() {
    assertThat(JobType.SEND_EMAIL.maxAttempts()).isOne();
  }

  @Test
  void anEmailIsReplayedAfter15MinutesThen1HourThen6HoursAndNoMore() {
    assertThat(JobType.SEND_EMAIL.replayDelayAfter(0)).contains(Duration.ofMinutes(15));
    assertThat(JobType.SEND_EMAIL.replayDelayAfter(1)).contains(Duration.ofHours(1));
    assertThat(JobType.SEND_EMAIL.replayDelayAfter(2)).contains(Duration.ofHours(6));
    assertThat(JobType.SEND_EMAIL.replayDelayAfter(3)).isEmpty();
  }

  @Test
  void aPushIsReplayedEveryTwoHoursFiveTimes() {
    for (int failedReplays = 0; failedReplays < 5; failedReplays++) {
      assertThat(JobType.SEND_PUSH.replayDelayAfter(failedReplays)).contains(Duration.ofHours(2));
    }
    assertThat(JobType.SEND_PUSH.replayDelayAfter(5)).isEmpty();
  }

  @Test
  void thePushGetsFiveAttempts() {
    assertThat(JobType.SEND_PUSH.maxAttempts()).isEqualTo(5);
  }

  @Test
  void theSignatureReconciliationStartsRetryingAfterTenSeconds() {
    assertThat(JobType.RECONCILE_CONTRACT_SIGNATURE.maxAttempts()).isEqualTo(5);
    assertThat(JobType.RECONCILE_CONTRACT_SIGNATURE.backoffAfter(1))
        .isEqualTo(Duration.ofSeconds(10));
    assertThat(JobType.RECONCILE_CONTRACT_SIGNATURE.backoffAfter(5))
        .isEqualTo(Duration.ofMinutes(2));
    assertThat(JobType.RECONCILE_CONTRACT_SIGNATURE.replayDelayAfter(2))
        .contains(Duration.ofHours(6));
  }

  @Test
  void theProviderCancellationIsReplayedAfter15MinutesThen1HourAndNoMore() {
    assertThat(JobType.CANCEL_SIGNATURE_DOCUMENT.maxAttempts()).isEqualTo(5);
    assertThat(JobType.CANCEL_SIGNATURE_DOCUMENT.replayDelayAfter(0))
        .contains(Duration.ofMinutes(15));
    assertThat(JobType.CANCEL_SIGNATURE_DOCUMENT.replayDelayAfter(1)).contains(Duration.ofHours(1));
    assertThat(JobType.CANCEL_SIGNATURE_DOCUMENT.replayDelayAfter(2)).isEmpty();
  }

  // A provider document takes a few seconds to show up in the search that avoids a second one.
  @Test
  void theSignatureSendingWaitsThirtySecondsBeforeTheFirstRetry() {
    assertThat(JobType.SEND_CONTRACT_FOR_SIGNATURE.maxAttempts()).isEqualTo(5);
    assertThat(JobType.SEND_CONTRACT_FOR_SIGNATURE.backoffAfter(1))
        .isEqualTo(Duration.ofSeconds(30));
    assertThat(JobType.SEND_CONTRACT_FOR_SIGNATURE.backoffAfter(4))
        .isEqualTo(Duration.ofMinutes(2));
    assertThat(JobType.SEND_CONTRACT_FOR_SIGNATURE.replayDelayAfter(0))
        .contains(Duration.ofMinutes(15));
  }

  @Test
  void theCompetingRetirementRetriesFiveTimesAndReplaysUpToSixHours() {
    assertThat(JobType.RETIRE_COMPETING_NEGOTIATIONS.maxAttempts()).isEqualTo(5);
    assertThat(JobType.RETIRE_COMPETING_NEGOTIATIONS.backoffAfter(1))
        .isEqualTo(Duration.ofSeconds(10));
    assertThat(JobType.RETIRE_COMPETING_NEGOTIATIONS.backoffAfter(5))
        .isEqualTo(Duration.ofMinutes(2));
    assertThat(JobType.RETIRE_COMPETING_NEGOTIATIONS.replayDelayAfter(0))
        .contains(Duration.ofMinutes(15));
    assertThat(JobType.RETIRE_COMPETING_NEGOTIATIONS.replayDelayAfter(1))
        .contains(Duration.ofHours(1));
    assertThat(JobType.RETIRE_COMPETING_NEGOTIATIONS.replayDelayAfter(2))
        .contains(Duration.ofHours(6));
    assertThat(JobType.RETIRE_COMPETING_NEGOTIATIONS.replayDelayAfter(3)).isEmpty();
  }

  @Test
  void theDeadlineReminderUsesTheSameRetryScheduleAsCompetingRetirement() {
    assertThat(JobType.REMIND_DEADLINE.maxAttempts()).isEqualTo(5);
    assertThat(JobType.REMIND_DEADLINE.backoffAfter(1)).isEqualTo(Duration.ofSeconds(10));
    assertThat(JobType.REMIND_DEADLINE.backoffAfter(5)).isEqualTo(Duration.ofMinutes(2));
    assertThat(JobType.REMIND_DEADLINE.replayDelayAfter(0)).contains(Duration.ofMinutes(15));
    assertThat(JobType.REMIND_DEADLINE.replayDelayAfter(1)).contains(Duration.ofHours(1));
    assertThat(JobType.REMIND_DEADLINE.replayDelayAfter(2)).contains(Duration.ofHours(6));
    assertThat(JobType.REMIND_DEADLINE.replayDelayAfter(3)).isEmpty();
  }
}
