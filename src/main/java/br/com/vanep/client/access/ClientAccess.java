package br.com.vanep.client.access;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.client.repository.ClientRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class ClientAccess {

  private final ClientRepository clients;

  public ClientAccess(ClientRepository clients) {
    this.clients = clients;
  }

  public boolean show(String clientToken, Authentication authentication) {
    return isAdminOrOwner(clientToken, authentication);
  }

  public boolean updatePhoto(String clientToken, Authentication authentication) {
    return isAdminOrOwner(clientToken, authentication);
  }

  private boolean isAdminOrOwner(String clientToken, Authentication authentication) {
    return SecurityHelper.isAdmin(authentication)
        || (SecurityHelper.isClient(authentication) && isOwner(clientToken, authentication));
  }

  private boolean isOwner(String clientToken, Authentication authentication) {
    return SecurityHelper.getCallerUid(authentication)
        .flatMap(uid -> clients.findUserTokenByClientToken(clientToken).map(uid::equals))
        .orElse(false);
  }
}
