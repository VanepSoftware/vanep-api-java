package br.com.vanep.dependentguardian.event;

import br.com.vanep.notification.enums.NotificationType;

public record DependentGuardianEvent(
    NotificationType type,
    Long recipientUserId,
    String dependentToken,
    String dependentName,
    String actorFirstName) {}
