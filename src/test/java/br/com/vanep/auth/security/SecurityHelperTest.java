package br.com.vanep.auth.security;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.shared.access.CallerJwt;
import br.com.vanep.user.enums.UserType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.core.Authentication;

class SecurityHelperTest {

  @ParameterizedTest
  @EnumSource(UserType.class)
  void eachUserTypeMatchesOnlyItsOwnCheck(UserType type) {
    Authentication caller = CallerJwt.authenticationOf(type, "uid");

    assertThat(SecurityHelper.isAdmin(caller)).isEqualTo(type == UserType.ADMIN);
    assertThat(SecurityHelper.isDriver(caller)).isEqualTo(type == UserType.DRIVER);
    assertThat(SecurityHelper.isClient(caller)).isEqualTo(type == UserType.CLIENT);
    assertThat(SecurityHelper.isAssistant(caller)).isEqualTo(type == UserType.ASSISTANT);
  }

  @Test
  void aMissingAuthenticationHasNoUserType() {
    assertThat(SecurityHelper.isAdmin(null)).isFalse();
    assertThat(SecurityHelper.isDriver(null)).isFalse();
    assertThat(SecurityHelper.isClient(null)).isFalse();
    assertThat(SecurityHelper.isAssistant(null)).isFalse();
  }
}
