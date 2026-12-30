package br.com.vanep.notification.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import br.com.vanep.notification.repository.NotificationRepository;
import br.com.vanep.shared.access.CallerJwt;
import br.com.vanep.user.enums.UserType;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.TestingAuthenticationToken;

@ExtendWith(MockitoExtension.class)
class NotificationAccessTest {

  @Mock private NotificationRepository notifications;

  @InjectMocks private NotificationAccess access;

  @ParameterizedTest
  @EnumSource(UserType.class)
  void onlyTheRecipientMarksItRead(UserType type) {
    when(notifications.findUserTokenByToken("record")).thenReturn(Optional.of("owner-uid"));

    assertThat(access.markRead("record", CallerJwt.authenticationOf(type, "owner-uid"))).isTrue();
    assertThat(access.markRead("record", CallerJwt.authenticationOf(type, "other-uid"))).isFalse();
  }

  @Test
  void anUnknownNotificationIsRefused() {
    when(notifications.findUserTokenByToken("missing")).thenReturn(Optional.empty());

    assertThat(access.markRead("missing", CallerJwt.authenticationOf(UserType.CLIENT, "uid")))
        .isFalse();
  }

  @Test
  void aCallerWithoutUidIsRefused() {
    assertThat(access.markRead("record", new TestingAuthenticationToken("user", "n/a"))).isFalse();
  }
}
