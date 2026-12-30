package br.com.vanep.clientrating.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import br.com.vanep.clientrating.repository.ClientRatingRepository;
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
class ClientRatingAccessTest {

  @FunctionalInterface
  interface Rule {
    boolean allows(ClientRatingAccess access, String token, Authentication caller);
  }

  @Mock private ClientRatingRepository repository;

  @InjectMocks private ClientRatingAccess access;

  static Stream<Arguments> ownerRules() {
    return Stream.of(Arguments.of("delete", (Rule) ClientRatingAccess::delete));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("ownerRules")
  void theOwnerIsAllowedAndAnotherIsNot(String name, Rule rule) {
    when(repository.findDriverUserTokenByRatingToken("record"))
        .thenReturn(Optional.of("owner-uid"));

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
    when(repository.findDriverUserTokenByRatingToken("missing")).thenReturn(Optional.empty());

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
