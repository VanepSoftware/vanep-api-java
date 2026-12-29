package br.com.vanep.deadlinereminder.handler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import br.com.vanep.deadlinereminder.enums.DeadlineKind;
import br.com.vanep.deadlinereminder.service.DeadlineReminderService;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.handler.PermanentJobFailureException;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RemindDeadlineJobHandlerTest {

  @Mock private DeadlineReminderService reminders;

  @Test
  void delegatesValidPayloadToDeadlineReminderService() {
    RemindDeadlineJobHandler handler = new RemindDeadlineJobHandler(reminders);
    Instant deadline = Instant.parse("2026-12-31T13:00:00Z");

    assertThat(handler.type()).isEqualTo(JobType.REMIND_DEADLINE);
    assertThat(handler.payloadType()).isEqualTo(RemindDeadlineJobHandler.Payload.class);
    assertThat(handler.transactional()).isTrue();

    handler.perform(
        new RemindDeadlineJobHandler.Payload(DeadlineKind.SERVICE_REQUEST, "req-1", deadline));

    verify(reminders).remind(DeadlineKind.SERVICE_REQUEST, "req-1", deadline);
  }

  @Test
  void failsPermanentlyWhenPayloadIsIncomplete() {
    RemindDeadlineJobHandler handler = new RemindDeadlineJobHandler(reminders);
    Instant deadline = Instant.parse("2026-12-31T13:00:00Z");

    assertThatThrownBy(() -> handler.perform(null))
        .isInstanceOf(PermanentJobFailureException.class);
    assertThatThrownBy(
            () -> handler.perform(new RemindDeadlineJobHandler.Payload(null, "req-1", deadline)))
        .isInstanceOf(PermanentJobFailureException.class);
    assertThatThrownBy(
            () ->
                handler.perform(
                    new RemindDeadlineJobHandler.Payload(DeadlineKind.PROPOSAL, " ", deadline)))
        .isInstanceOf(PermanentJobFailureException.class);
    assertThatThrownBy(
            () ->
                handler.perform(
                    new RemindDeadlineJobHandler.Payload(DeadlineKind.PROPOSAL, "prop-1", null)))
        .isInstanceOf(PermanentJobFailureException.class);

    verifyNoInteractions(reminders);
  }
}
