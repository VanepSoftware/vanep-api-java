package br.com.vanep.auth.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import br.com.vanep.auth.oauth.OAuthAccountService;
import br.com.vanep.auth.security.VanepUserDetails;
import br.com.vanep.user.enums.AuthProvider;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.MessageSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.ui.ConcurrentModel;
import org.springframework.validation.BeanPropertyBindingResult;

@ExtendWith(MockitoExtension.class)
class SignupControllerTest {

  @Mock private OAuthAccountService accounts;
  @Mock private RegistrationService registrationService;
  @Mock private MessageSource messages;

  @AfterEach
  void tearDown() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void completingSignupStoresVanepUserDetailsWithUserTokenInSecurityContext() {
    UserModel user = new UserModel();
    user.setEmail("new@vanep.com");
    user.setToken("usr-tok-signup");
    user.setType(UserType.CLIENT);
    user.setVerified(true);

    SignupForm form = new SignupForm();
    form.setType(UserType.CLIENT);
    form.setDocument("52998224725");
    form.setPhone("11999999999");

    when(accounts.completeRegistration(
            eq(AuthProvider.GOOGLE),
            eq("g-sub-1"),
            eq("new@vanep.com"),
            eq("New Person"),
            any(SignupForm.class)))
        .thenReturn(user);

    OidcIdToken idToken =
        new OidcIdToken(
            "id-tok",
            Instant.now(),
            Instant.now().plusSeconds(300),
            Map.of("sub", "g-sub-1", "email", "new@vanep.com", "name", "New Person"));
    OidcUser principal =
        new DefaultOidcUser(
            List.of(new SimpleGrantedAuthority("ROLE_PRE_REGISTER")),
            idToken,
            new OidcUserInfo(
                Map.of("sub", "g-sub-1", "email", "new@vanep.com", "name", "New Person")),
            "email");

    MockHttpServletRequest request = new MockHttpServletRequest();
    MockHttpServletResponse response = new MockHttpServletResponse();
    SignupController controller = new SignupController(accounts, registrationService, messages);

    String view =
        controller.submit(
            principal,
            form,
            new BeanPropertyBindingResult(form, "signupForm"),
            new ConcurrentModel(),
            request,
            response);

    assertThat(view).isEqualTo("redirect:/");
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    assertThat(authentication).isNotNull();
    assertThat(authentication.getPrincipal()).isInstanceOf(VanepUserDetails.class);
    VanepUserDetails details = (VanepUserDetails) authentication.getPrincipal();
    assertThat(details.getUsername()).isEqualTo("new@vanep.com");
    assertThat(details.getUserToken()).isEqualTo("usr-tok-signup");
    assertThat(details.getPassword()).isNull();
  }
}
