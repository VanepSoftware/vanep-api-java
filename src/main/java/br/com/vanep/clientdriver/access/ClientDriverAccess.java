package br.com.vanep.clientdriver.access;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.clientdriver.repository.ClientDriverRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class ClientDriverAccess {

  private final ClientDriverRepository links;

  public ClientDriverAccess(ClientDriverRepository links) {
    this.links = links;
  }

  public boolean show(String linkToken, Authentication authentication) {
    return SecurityHelper.isAdmin(authentication) || isParty(linkToken, authentication);
  }

  public boolean block(String linkToken, Authentication authentication) {
    return isParty(linkToken, authentication);
  }

  public boolean unblock(String linkToken, Authentication authentication) {
    return isParty(linkToken, authentication);
  }

  public boolean isParty(String linkToken, Authentication authentication) {
    return SecurityHelper.getCallerUid(authentication)
        .map(
            uid ->
                (SecurityHelper.isClient(authentication) && isTheClient(linkToken, uid))
                    || (SecurityHelper.isDriver(authentication) && isTheDriver(linkToken, uid)))
        .orElse(false);
  }

  private boolean isTheClient(String linkToken, String uid) {
    return links.findClientUserTokenByLinkToken(linkToken).map(uid::equals).orElse(false);
  }

  private boolean isTheDriver(String linkToken, String uid) {
    return links.findDriverUserTokenByLinkToken(linkToken).map(uid::equals).orElse(false);
  }
}
