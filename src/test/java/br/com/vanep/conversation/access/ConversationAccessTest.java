package br.com.vanep.conversation.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;

import br.com.vanep.conversation.repository.ConversationRepository;
import br.com.vanep.shared.access.CallerJwt;
import br.com.vanep.user.enums.UserType;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;

@ExtendWith(MockitoExtension.class)
class ConversationAccessTest {

  private static final Authentication ADMIN =
      CallerJwt.authenticationOf(UserType.ADMIN, "client-uid");

  @FunctionalInterface
  interface Rule {
    boolean allows(ConversationAccess access, String token, Authentication caller);
  }

  @Mock private ConversationRepository repository;

  @InjectMocks private ConversationAccess access;

  @BeforeEach
  void setUp() {
    lenient()
        .when(repository.findClientUserTokenByToken("record"))
        .thenReturn(Optional.of("client-uid"));
    lenient()
        .when(repository.findDriverUserTokenByToken("record"))
        .thenReturn(Optional.of("driver-uid"));
  }

  static Stream<Arguments> rules() {
    return Stream.of(
        Arguments.of("showMessages", (Rule) ConversationAccess::showMessages),
        Arguments.of("sendMessage", (Rule) ConversationAccess::sendMessage));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("rules")
  void onlyTheTwoPartiesAreAllowed(String name, Rule rule) {
    assertThat(rule.allows(access, "record", callerOf(UserType.CLIENT, "client-uid"))).isTrue();
    assertThat(rule.allows(access, "record", callerOf(UserType.DRIVER, "driver-uid"))).isTrue();
    assertThat(rule.allows(access, "record", callerOf(UserType.CLIENT, "other-uid"))).isFalse();
    assertThat(rule.allows(access, "record", callerOf(UserType.DRIVER, "other-uid"))).isFalse();
    assertThat(rule.allows(access, "record", callerOf(UserType.ASSISTANT, "driver-uid"))).isFalse();
    assertThat(rule.allows(access, "missing", callerOf(UserType.CLIENT, "client-uid"))).isFalse();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("rules")
  void aPartyOnlyCountsWithTheirOwnUserType(String name, Rule rule) {
    assertThat(rule.allows(access, "record", callerOf(UserType.DRIVER, "client-uid"))).isFalse();
    assertThat(rule.allows(access, "record", callerOf(UserType.CLIENT, "driver-uid"))).isFalse();
  }

  @Test
  void anAdminIsNotAParty() {
    assertThat(access.showMessages("record", ADMIN)).isFalse();
    assertThat(access.sendMessage("record", ADMIN)).isFalse();
    verifyNoInteractions(repository);
  }

  private static Authentication callerOf(UserType type, String uid) {
    return CallerJwt.authenticationOf(type, uid);
  }
}
