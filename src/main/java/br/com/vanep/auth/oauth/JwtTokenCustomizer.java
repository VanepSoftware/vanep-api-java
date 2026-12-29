package br.com.vanep.auth.oauth;

import br.com.vanep.assistant.repository.AssistantRepository;
import br.com.vanep.driver.DriverRepository;
import br.com.vanep.user.enums.UserType;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.util.ArrayList;
import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.stereotype.Component;

@Component
public class JwtTokenCustomizer implements OAuth2TokenCustomizer<JwtEncodingContext> {

  private final UserRepository users;
  private final DriverRepository drivers;
  private final AssistantRepository assistants;
  private final PrincipalUserTokenResolver tokenResolver;

  public JwtTokenCustomizer(
      UserRepository users,
      DriverRepository drivers,
      AssistantRepository assistants,
      PrincipalUserTokenResolver tokenResolver) {
    this.users = users;
    this.drivers = drivers;
    this.assistants = assistants;
    this.tokenResolver = tokenResolver;
  }

  @Override
  public void customize(JwtEncodingContext context) {
    if (!OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType())) {
      return;
    }
    Authentication principal = context.getPrincipal();
    String userToken =
        tokenResolver.resolve(principal).orElseThrow(JwtTokenCustomizer::unresolvedUser);
    UserModel user = users.findByToken(userToken).orElseThrow(JwtTokenCustomizer::unresolvedUser);
    context.getClaims().claim("uid", user.getToken());
    context.getClaims().claim("user_type", user.getType().name());
    context.getClaims().claim("roles", new ArrayList<>(List.of("ROLE_" + user.getType().name())));
    if (user.getType() == UserType.DRIVER) {
      drivers
          .findByUserId(user.getId())
          .ifPresent(
              driver ->
                  context.getClaims().claim("driver_status", driver.getApprovalStatus().name()));
    }
    if (user.getType() == UserType.ASSISTANT) {
      assistants
          .findByUserId(user.getId())
          .ifPresent(
              assistant ->
                  context.getClaims().claim("assistant_status", assistant.getStatus().name()));
    }
  }

  private static OAuth2AuthenticationException unresolvedUser() {
    return new OAuth2AuthenticationException(new OAuth2Error(OAuth2ErrorCodes.INVALID_GRANT));
  }
}
