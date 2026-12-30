package br.com.vanep.vehicle.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import br.com.vanep.shared.access.CallerJwt;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.vehicle.repository.VehicleRepository;
import java.util.Optional;
import java.util.stream.Stream;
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
class VehicleAccessTest {

  @FunctionalInterface
  interface Rule {
    boolean allows(VehicleAccess access, String token, Authentication caller);
  }

  @Mock private VehicleRepository repository;

  @InjectMocks private VehicleAccess access;

  static Stream<Arguments> ownerRules() {
    return Stream.of(
        Arguments.of("show", (Rule) VehicleAccess::show),
        Arguments.of("update", (Rule) VehicleAccess::update),
        Arguments.of("delete", (Rule) VehicleAccess::delete),
        Arguments.of("restore", (Rule) VehicleAccess::restore));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("ownerRules")
  void theOwnerIsAllowedAndAnotherIsNot(String name, Rule rule) {
    when(repository.findDriverUserTokenByVehicleToken("record"))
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
    when(repository.findDriverUserTokenByVehicleToken("missing")).thenReturn(Optional.empty());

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

  @Test
  void anySignedInUserSeesThePhotoOfASearchResult() {
    when(repository.existsOfSearchableDriverByToken("searchable")).thenReturn(true);
    when(repository.existsOfSearchableDriverByToken("hidden")).thenReturn(false);
    Authentication client = CallerJwt.authenticationOf(UserType.CLIENT, "uid");

    assertThat(access.showPhoto("searchable", client)).isTrue();
    assertThat(access.showPhoto("hidden", client)).isFalse();
  }

  @Test
  void theOwnerSeesTheirOwnPhotoOutsideTheSearch() {
    when(repository.findDriverUserTokenByVehicleToken("hidden"))
        .thenReturn(Optional.of("owner-uid"));

    assertThat(access.showPhoto("hidden", CallerJwt.authenticationOf(UserType.DRIVER, "owner-uid")))
        .isTrue();
  }
}
