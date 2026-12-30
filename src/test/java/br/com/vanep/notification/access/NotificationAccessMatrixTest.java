package br.com.vanep.notification.access;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import br.com.vanep.notification.enums.NotificationType;
import br.com.vanep.notification.model.NotificationModel;
import br.com.vanep.notification.repository.NotificationRepository;
import br.com.vanep.shared.access.AccessMatrixSupport;
import br.com.vanep.user.model.UserModel;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;

class NotificationAccessMatrixTest extends AccessMatrixSupport {

  @Autowired private NotificationRepository notifications;

  private String notification;
  private String adminNotification;
  private String assistantNotification;

  @Override
  protected void createRecords() {
    notification = createNotification(driver.getUser()).getToken();
    adminNotification = createNotification(admin).getToken();
    assistantNotification = createNotification(assistant.getUser()).getToken();
  }

  @Override
  protected List<Route> routes() {
    return List.of(
        route(
            "POST /notifications/{token}/read of a driver",
            204,
            () -> post("/api/notifications/{token}/read", notification),
            Caller.DRIVER),
        route(
            "POST /notifications/{token}/read of an admin",
            204,
            () -> post("/api/notifications/{token}/read", adminNotification),
            Caller.ADMIN),
        route(
            "POST /notifications/{token}/read of an assistant",
            204,
            () -> post("/api/notifications/{token}/read", assistantNotification),
            Caller.ASSISTANT));
  }

  private NotificationModel createNotification(UserModel owner) {
    NotificationModel created = new NotificationModel();
    created.setUserId(owner.getId());
    created.setType(NotificationType.CHAT_MESSAGE);
    created.setTitle("Title");
    created.setBody("Body");
    created.setData(Map.of());
    return notifications.save(created);
  }
}
