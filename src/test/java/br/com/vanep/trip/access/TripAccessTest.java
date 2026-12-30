package br.com.vanep.trip.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import br.com.vanep.shared.access.CallerJwt;
import br.com.vanep.trip.repository.TripRepository;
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
class TripAccessTest {

  @FunctionalInterface
  interface Rule {
    boolean allows(TripAccess access, String token, Authentication caller);
  }

  @Mock private TripRepository repository;

  @InjectMocks private TripAccess access;

  static Stream<Arguments> ownerRules() {
    return Stream.of(
        Arguments.of("show", (Rule) TripAccess::show),
        Arguments.of("update", (Rule) TripAccess::update));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("ownerRules")
  void theOwnerIsAllowedAndAnotherIsNot(String name, Rule rule) {
    when(repository.findDriverUserTokenByTripToken("record")).thenReturn(Optional.of("owner-uid"));

    assertThat(
            rule.allows(access, "record", CallerJwt.authenticationOf(UserType.DRIVER, "owner-uid")))
        .isTrue();
    assertThat(
            rule.allows(access, "record", CallerJwt.authenticationOf(UserType.DRIVER, "other-uid")))
        .isFalse();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("ownerRules")
  void aRecordWithoutOwnerIsRefused(String name, Rule rule) {
    when(repository.findDriverUserTokenByTripToken("missing")).thenReturn(Optional.empty());

    assertThat(
            rule.allows(
                access, "missing", CallerJwt.authenticationOf(UserType.DRIVER, "owner-uid")))
        .isFalse();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("ownerRules")
  void theUserTypeDecidesWithoutLookingUpTheOwner(String name, Rule rule) {
    assertThat(rule.allows(access, "record", CallerJwt.authenticationOf(UserType.ADMIN, "uid")))
        .isTrue();
    assertThat(rule.allows(access, "record", CallerJwt.authenticationOf(UserType.CLIENT, "uid")))
        .isFalse();
    assertThat(rule.allows(access, "record", CallerJwt.authenticationOf(UserType.ASSISTANT, "uid")))
        .isFalse();
    verifyNoInteractions(repository);
  }
}
