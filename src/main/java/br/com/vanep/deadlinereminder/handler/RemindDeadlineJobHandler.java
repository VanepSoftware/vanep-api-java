package br.com.vanep.deadlinereminder.handler;

import br.com.vanep.deadlinereminder.enums.DeadlineKind;
import br.com.vanep.deadlinereminder.service.DeadlineReminderService;
import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.handler.JobHandler;
import br.com.vanep.job.handler.PermanentJobFailureException;
import java.time.Instant;
import org.springframework.stereotype.Component;

@Component
public class RemindDeadlineJobHandler implements JobHandler<RemindDeadlineJobHandler.Payload> {

  public record Payload(DeadlineKind kind, String token, Instant deadline) {}

  private final DeadlineReminderService reminders;

  public RemindDeadlineJobHandler(DeadlineReminderService reminders) {
    this.reminders = reminders;
  }

  @Override
  public JobType type() {
    return JobType.REMIND_DEADLINE;
  }

  @Override
  public Class<Payload> payloadType() {
    return Payload.class;
  }

  @Override
  public void perform(Payload payload) {
    if (payload == null
        || payload.kind() == null
        || payload.token() == null
        || payload.token().isBlank()
        || payload.deadline() == null) {
      throw new PermanentJobFailureException("Deadline reminder job payload is incomplete.");
    }
    reminders.remind(payload.kind(), payload.token(), payload.deadline());
  }
}
