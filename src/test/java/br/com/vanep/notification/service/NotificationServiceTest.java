package br.com.vanep.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import br.com.vanep.job.enums.JobType;
import br.com.vanep.job.service.JobService;
import br.com.vanep.notification.dto.NotificationResponseDTO;
import br.com.vanep.notification.enums.NotificationType;
import br.com.vanep.notification.handler.SendPushJobHandler;
import br.com.vanep.notification.model.NotificationModel;
import br.com.vanep.notification.repository.NotificationRepository;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.service.UserService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

  private static final Instant NOW = Instant.parse("2026-11-22T12:00:00Z");

  @Mock private NotificationRepository notifications;
  @Mock private JobService jobs;
  @Mock private UserService users;
  @Captor private ArgumentCaptor<NotificationModel> saved;

  private NotificationService service;

  @BeforeEach
  void setUp() {
    service = new NotificationService(notifications, jobs, users, Clock.fixed(NOW, ZoneOffset.UTC));
  }

  @Test
  void storesTheNotificationThenEnqueuesItsPush() {
    when(notifications.save(any()))
        .thenAnswer(
            call -> {
              NotificationModel notification = call.getArgument(0);
              notification.setToken("n-1");
              return notification;
            });

    service.notifyUser(
        7L,
        NotificationType.PROPOSAL_RECEIVED,
        "Nova proposta",
        "Toque para ver.",
        Map.of("proposalToken", "prop-1"));

    InOrder order = inOrder(notifications, jobs);
    order.verify(notifications).save(saved.capture());
    order.verify(jobs).enqueue(JobType.SEND_PUSH, new SendPushJobHandler.Payload("n-1", null), NOW);
    NotificationModel notification = saved.getValue();
    assertThat(notification.getUserId()).isEqualTo(7L);
    assertThat(notification.getType()).isEqualTo(NotificationType.PROPOSAL_RECEIVED);
    assertThat(notification.getTitle()).isEqualTo("Nova proposta");
    assertThat(notification.getBody()).isEqualTo("Toque para ver.");
    assertThat(notification.getData()).containsExactly(Map.entry("proposalToken", "prop-1"));
    assertThat(notification.getReadAt()).isNull();
  }

  @Test
  void storesTheNotificationImmediatelyAndSchedulesPushAtFuturePushAt() {
    when(notifications.save(any()))
        .thenAnswer(
            call -> {
              NotificationModel notification = call.getArgument(0);
              notification.setToken("n-2");
              return notification;
            });
    Instant pushAt = NOW.plusSeconds(3600);

    service.notifyUser(
        7L,
        NotificationType.CONTRACT_STARTED,
        "Início do transporte",
        "O transporte de Lucas com Carlos tem início hoje.",
        Map.of("contractToken", "c-1"),
        pushAt);

    InOrder order = inOrder(notifications, jobs);
    order.verify(notifications).save(saved.capture());
    order
        .verify(jobs)
        .enqueue(JobType.SEND_PUSH, new SendPushJobHandler.Payload("n-2", null), pushAt);
    NotificationModel notification = saved.getValue();
    assertThat(notification.getUserId()).isEqualTo(7L);
    assertThat(notification.getType()).isEqualTo(NotificationType.CONTRACT_STARTED);
    assertThat(notification.getTitle()).isEqualTo("Início do transporte");
    assertThat(notification.getBody())
        .isEqualTo("O transporte de Lucas com Carlos tem início hoje.");
    assertThat(notification.getData()).containsExactly(Map.entry("contractToken", "c-1"));
  }

  @Test
  void clampsPastEqualOrNullPushAtToNow() {
    when(notifications.save(any()))
        .thenAnswer(
            call -> {
              NotificationModel notification = call.getArgument(0);
              notification.setToken("n-3");
              return notification;
            });

    service.notifyUser(
        7L, NotificationType.CONTRACT_STARTED, "Title", "Body", Map.of(), NOW.minusSeconds(60));
    service.notifyUser(7L, NotificationType.CONTRACT_STARTED, "Title", "Body", Map.of(), NOW);
    service.notifyUser(7L, NotificationType.CONTRACT_STARTED, "Title", "Body", Map.of(), null);

    verify(jobs, org.mockito.Mockito.times(3))
        .enqueue(JobType.SEND_PUSH, new SendPushJobHandler.Payload("n-3", null), NOW);
  }

  // The longest names still fit, so a notification never undoes the change it tells about.
  @Test
  void aTextTooLongForTheNotificationIsShortened() {
    NotificationModel notification =
        service.newNotification(
            7L, NotificationType.CONTRACT_CANCELLED, "t".repeat(121), "b".repeat(501), Map.of());

    assertThat(notification.getTitle()).isEqualTo("t".repeat(119) + "…");
    assertThat(notification.getBody()).isEqualTo("b".repeat(499) + "…");
  }

  @Test
  void shorteningNeverSplitsAUtf16SurrogatePair() {
    String withEmojiAtCut = "t".repeat(118) + "\uD83D\uDE8C" + "extra";

    String shortened = NotificationService.shorten(withEmojiAtCut, 120);

    assertThat(shortened).isEqualTo("t".repeat(118) + "…");
    assertThat(Character.isHighSurrogate(shortened.charAt(shortened.length() - 2))).isFalse();
  }

  @Test
  void thePushDataCarriesTheTypeAndTheNotificationToken() {
    NotificationModel stored = notification("n-1", NotificationType.CHAT_MESSAGE);

    assertThat(service.pushData(stored))
        .containsExactlyInAnyOrderEntriesOf(
            Map.of("type", "CHAT_MESSAGE", "notificationToken", "n-1", "conversationToken", "c-1"));
  }

  @Test
  void findsANotificationByToken() {
    NotificationModel stored = notification("n-1", NotificationType.CHAT_MESSAGE);
    when(notifications.findByToken("n-1")).thenReturn(Optional.of(stored));

    assertThat(service.findByToken("n-1")).containsSame(stored);
  }

  @Test
  void listsTheCallersNotificationsNewestFirstIgnoringClientSorting() {
    when(users.requireByToken("maria-uid")).thenReturn(user(7L));
    NotificationModel stored = notification("n-1", NotificationType.CHAT_MESSAGE);
    when(notifications.findByUserIdNewestFirst(7L, PageRequest.of(1, 5)))
        .thenReturn(new PageImpl<>(List.of(stored), PageRequest.of(1, 5), 6));

    Page<NotificationResponseDTO> page =
        service.listMine("maria-uid", PageRequest.of(1, 5, Sort.by("title")));

    assertThat(page.getTotalElements()).isEqualTo(6);
    assertThat(page.getContent())
        .containsExactly(
            new NotificationResponseDTO(
                "n-1",
                NotificationType.CHAT_MESSAGE,
                "title",
                "body",
                Map.of("conversationToken", "c-1"),
                NOW,
                null));
  }

  @Test
  void countsTheCallersUnreadNotifications() {
    when(users.requireByToken("maria-uid")).thenReturn(user(7L));
    when(notifications.countByUserIdAndReadAtIsNull(7L)).thenReturn(3L);

    assertThat(service.countMyUnread("maria-uid")).isEqualTo(3L);
  }

  @Test
  void marksOneNotificationReadNow() {
    service.markRead("n-1");

    verify(notifications).markRead("n-1", NOW);
  }

  @Test
  void marksAllOfTheCallersNotificationsReadNow() {
    when(users.requireByToken("maria-uid")).thenReturn(user(7L));

    service.markAllMineRead("maria-uid");

    verify(notifications).markAllRead(eq(7L), eq(NOW));
  }

  private NotificationModel notification(String token, NotificationType type) {
    NotificationModel notification = new NotificationModel();
    notification.setToken(token);
    notification.setUserId(7L);
    notification.setType(type);
    notification.setTitle("title");
    notification.setBody("body");
    notification.setData(Map.of("conversationToken", "c-1"));
    notification.setCreatedAt(NOW);
    return notification;
  }

  private UserModel user(Long id) {
    UserModel user = new UserModel();
    user.setId(id);
    return user;
  }
}
