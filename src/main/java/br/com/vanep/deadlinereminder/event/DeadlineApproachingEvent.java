package br.com.vanep.deadlinereminder.event;

import br.com.vanep.notification.enums.NotificationType;
import java.time.Instant;

public record DeadlineApproachingEvent(
    NotificationType type,
    String itemToken,
    Long recipientUserId,
    String counterpartName,
    Instant deadline) {}
