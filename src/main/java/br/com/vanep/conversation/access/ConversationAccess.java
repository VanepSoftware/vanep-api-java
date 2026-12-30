package br.com.vanep.conversation.access;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.conversation.repository.ConversationRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class ConversationAccess {

  private final ConversationRepository conversations;

  public ConversationAccess(ConversationRepository conversations) {
    this.conversations = conversations;
  }

  public boolean showMessages(String conversationToken, Authentication authentication) {
    return isParty(conversationToken, authentication);
  }

  public boolean sendMessage(String conversationToken, Authentication authentication) {
    return isParty(conversationToken, authentication);
  }

  private boolean isParty(String conversationToken, Authentication authentication) {
    return SecurityHelper.getCallerUid(authentication)
        .map(
            uid ->
                (SecurityHelper.isClient(authentication) && isTheClient(conversationToken, uid))
                    || (SecurityHelper.isDriver(authentication)
                        && isTheDriver(conversationToken, uid)))
        .orElse(false);
  }

  private boolean isTheClient(String conversationToken, String uid) {
    return conversations
        .findClientUserTokenByToken(conversationToken)
        .map(uid::equals)
        .orElse(false);
  }

  private boolean isTheDriver(String conversationToken, String uid) {
    return conversations
        .findDriverUserTokenByToken(conversationToken)
        .map(uid::equals)
        .orElse(false);
  }
}
