package br.com.vanep.assistant.access;

import br.com.vanep.assistant.model.AssistantModel;
import br.com.vanep.assistant.repository.AssistantInviteRepository;
import br.com.vanep.assistant.repository.AssistantRepository;
import br.com.vanep.auth.security.SecurityHelper;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class AssistantAccess {

  private final AssistantRepository assistants;
  private final AssistantInviteRepository invites;

  public AssistantAccess(AssistantRepository assistants, AssistantInviteRepository invites) {
    this.assistants = assistants;
    this.invites = invites;
  }

  public boolean cancelInvite(String inviteToken, Authentication authentication) {
    return SecurityHelper.isDriver(authentication)
        && SecurityHelper.getCallerUid(authentication)
            .flatMap(
                uid ->
                    invites
                        .findByToken(inviteToken)
                        .map(invite -> invite.getDriver().getUser().getToken().equals(uid)))
            .orElse(false);
  }

  public boolean pause(String assistantToken, Authentication authentication) {
    return isTheirDriver(assistantToken, authentication);
  }

  public boolean resume(String assistantToken, Authentication authentication) {
    return isTheirDriver(assistantToken, authentication);
  }

  public boolean revoke(String assistantToken, Authentication authentication) {
    return isTheirDriver(assistantToken, authentication);
  }

  public boolean showPhoto(String assistantToken, Authentication authentication) {
    return isTheirDriver(assistantToken, authentication)
        || isTheAssistant(assistantToken, authentication);
  }

  public boolean updatePhoto(String assistantToken, Authentication authentication) {
    return isTheirDriver(assistantToken, authentication)
        || isTheAssistant(assistantToken, authentication);
  }

  private boolean isTheirDriver(String assistantToken, Authentication authentication) {
    return SecurityHelper.isDriver(authentication)
        && SecurityHelper.getCallerUid(authentication)
            .flatMap(
                uid ->
                    assistants
                        .findByToken(assistantToken)
                        .map(AssistantModel::getDriver)
                        .map(driver -> driver.getUser().getToken().equals(uid)))
            .orElse(false);
  }

  private boolean isTheAssistant(String assistantToken, Authentication authentication) {
    return SecurityHelper.isAssistant(authentication)
        && SecurityHelper.getCallerUid(authentication)
            .flatMap(
                uid ->
                    assistants
                        .findByToken(assistantToken)
                        .map(assistant -> assistant.getUser().getToken().equals(uid)))
            .orElse(false);
  }
}
