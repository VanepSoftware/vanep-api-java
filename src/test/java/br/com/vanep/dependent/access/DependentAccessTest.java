package br.com.vanep.dependent.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.dependent.repository.DependentRepository;
import br.com.vanep.shared.access.CallerJwt;
import br.com.vanep.user.enums.UserType;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;

@ExtendWith(MockitoExtension.class)
class DependentAccessTest {

  private static final Authentication CLIENT =
      CallerJwt.authenticationOf(UserType.CLIENT, "client-uid");

  @FunctionalInterface
  interface Rule {
    boolean allows(DependentAccess access, String token, Authentication caller);
  }

  @Mock private DependentRepository dependents;
  @Mock private ClientRepository clients;

  @InjectMocks private DependentAccess access;

  static Stream<Arguments> rules() {
    return Stream.of(
        Arguments.of("show", (Rule) DependentAccess::show),
        Arguments.of("update", (Rule) DependentAccess::update),
        Arguments.of("delete", (Rule) DependentAccess::delete),
        Arguments.of("restore", (Rule) DependentAccess::restore));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("rules")
  void theOwnerIsAllowed(String name, Rule rule) {
    ownedBy("client-uid");

    assertThat(rule.allows(access, "dependent", CLIENT)).isTrue();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("rules")
  void anotherClientIsRefused(String name, Rule rule) {
    ownedBy("other-uid");
    when(clients.existsByUserToken("client-uid")).thenReturn(true);

    assertThat(rule.allows(access, "dependent", CLIENT)).isFalse();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("rules")
  void theServiceAnswersForAMissingDependent(String name, Rule rule) {
    when(dependents.findClientUserTokenByDependentToken("missing")).thenReturn(Optional.empty());

    assertThat(rule.allows(access, "missing", CLIENT)).isTrue();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("rules")
  void theServiceAnswersForAClientWithoutAProfile(String name, Rule rule) {
    ownedBy("other-uid");
    when(clients.existsByUserToken("client-uid")).thenReturn(false);

    assertThat(rule.allows(access, "dependent", CLIENT)).isTrue();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("rules")
  void theUserTypeDecidesWithoutALookup(String name, Rule rule) {
    assertThat(rule.allows(access, "dependent", callerOf(UserType.ADMIN))).isTrue();
    assertThat(rule.allows(access, "dependent", callerOf(UserType.DRIVER))).isFalse();
    assertThat(rule.allows(access, "dependent", callerOf(UserType.ASSISTANT))).isFalse();
    verifyNoInteractions(dependents, clients);
  }

  private void ownedBy(String uid) {
    when(dependents.findClientUserTokenByDependentToken("dependent")).thenReturn(Optional.of(uid));
  }

  private static Authentication callerOf(UserType type) {
    return CallerJwt.authenticationOf(type, "client-uid");
  }
}
