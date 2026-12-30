package br.com.vanep.assistant.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verifyNoInteractions;

import br.com.vanep.assistant.model.AssistantInviteModel;
import br.com.vanep.assistant.model.AssistantModel;
import br.com.vanep.assistant.repository.AssistantInviteRepository;
import br.com.vanep.assistant.repository.AssistantRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.shared.access.CallerJwt;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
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
class AssistantAccessTest {

  private static final Authentication DRIVER =
      CallerJwt.authenticationOf(UserType.DRIVER, "driver-uid");
  private static final Authentication OTHER_DRIVER =
      CallerJwt.authenticationOf(UserType.DRIVER, "other-uid");
  private static final Authentication ASSISTANT =
      CallerJwt.authenticationOf(UserType.ASSISTANT, "assistant-uid");
  private static final Authentication OTHER_ASSISTANT =
      CallerJwt.authenticationOf(UserType.ASSISTANT, "other-uid");
  private static final Authentication ADMIN =
      CallerJwt.authenticationOf(UserType.ADMIN, "driver-uid");

  @FunctionalInterface
  interface Rule {
    boolean allows(AssistantAccess access, String token, Authentication caller);
  }

  @Mock private AssistantRepository assistants;
  @Mock private AssistantInviteRepository invites;

  @InjectMocks private AssistantAccess access;

  @BeforeEach
  void setUp() {
    DriverModel driver = new DriverModel();
    driver.setUser(createUser("driver-uid"));
    AssistantModel linked = new AssistantModel();
    linked.setUser(createUser("assistant-uid"));
    linked.setDriver(driver);
    AssistantModel unlinked = new AssistantModel();
    unlinked.setUser(createUser("assistant-uid"));
    AssistantInviteModel invite = new AssistantInviteModel();
    invite.setDriver(driver);
    lenient().when(assistants.findByToken("linked")).thenReturn(Optional.of(linked));
    lenient().when(assistants.findByToken("unlinked")).thenReturn(Optional.of(unlinked));
    lenient().when(invites.findByToken("invite")).thenReturn(Optional.of(invite));
  }

  static Stream<Arguments> driverRules() {
    return Stream.of(
        Arguments.of("pause", (Rule) AssistantAccess::pause),
        Arguments.of("resume", (Rule) AssistantAccess::resume),
        Arguments.of("revoke", (Rule) AssistantAccess::revoke));
  }

  static Stream<Arguments> photoRules() {
    return Stream.of(
        Arguments.of("showPhoto", (Rule) AssistantAccess::showPhoto),
        Arguments.of("updatePhoto", (Rule) AssistantAccess::updatePhoto));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("driverRules")
  void onlyTheDriverOfTheAssistantManagesThem(String name, Rule rule) {
    assertThat(rule.allows(access, "linked", DRIVER)).isTrue();
    assertThat(rule.allows(access, "linked", OTHER_DRIVER)).isFalse();
    assertThat(rule.allows(access, "linked", ASSISTANT)).isFalse();
    assertThat(rule.allows(access, "linked", ADMIN)).isFalse();
    assertThat(rule.allows(access, "unlinked", DRIVER)).isFalse();
    assertThat(rule.allows(access, "missing", DRIVER)).isFalse();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("photoRules")
  void thePhotoBelongsToTheAssistantAndTheirDriver(String name, Rule rule) {
    assertThat(rule.allows(access, "linked", DRIVER)).isTrue();
    assertThat(rule.allows(access, "linked", ASSISTANT)).isTrue();
    assertThat(rule.allows(access, "unlinked", ASSISTANT)).isTrue();
    assertThat(rule.allows(access, "linked", OTHER_DRIVER)).isFalse();
    assertThat(rule.allows(access, "linked", OTHER_ASSISTANT)).isFalse();
    assertThat(rule.allows(access, "missing", ASSISTANT)).isFalse();
  }

  @Test
  void onlyTheDriverWhoInvitedCancelsTheInvite() {
    assertThat(access.cancelInvite("invite", DRIVER)).isTrue();
    assertThat(access.cancelInvite("invite", OTHER_DRIVER)).isFalse();
    assertThat(access.cancelInvite("missing", DRIVER)).isFalse();
    assertThat(access.cancelInvite("invite", ASSISTANT)).isFalse();
  }

  @Test
  void theUserTypeDecidesWithoutALookup() {
    assertThat(access.pause("linked", ADMIN)).isFalse();
    assertThat(access.updatePhoto("linked", ADMIN)).isFalse();
    assertThat(access.cancelInvite("invite", ADMIN)).isFalse();
    verifyNoInteractions(assistants, invites);
  }

  private static UserModel createUser(String uid) {
    UserModel user = new UserModel();
    user.setToken(uid);
    return user;
  }
}
