package br.com.vanep.notification.access;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.notification.repository.NotificationRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class NotificationAccess {

  private final NotificationRepository notifications;

  public NotificationAccess(NotificationRepository notifications) {
    this.notifications = notifications;
  }

  // Every user type receives notifications, so only the recipient matters.
  public boolean markRead(String notificationToken, Authentication authentication) {
    return SecurityHelper.getCallerUid(authentication)
        .flatMap(uid -> notifications.findUserTokenByToken(notificationToken).map(uid::equals))
        .orElse(false);
  }
}
