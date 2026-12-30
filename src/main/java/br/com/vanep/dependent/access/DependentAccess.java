package br.com.vanep.dependent.access;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.client.repository.ClientRepository;
import br.com.vanep.dependent.repository.DependentRepository;
import java.util.Optional;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class DependentAccess {

  private final DependentRepository dependents;
  private final ClientRepository clients;

  public DependentAccess(DependentRepository dependents, ClientRepository clients) {
    this.dependents = dependents;
    this.clients = clients;
  }

  public boolean show(String dependentToken, Authentication authentication) {
    return isAdminOrOwner(dependentToken, authentication);
  }

  public boolean update(String dependentToken, Authentication authentication) {
    return isAdminOrOwner(dependentToken, authentication);
  }

  public boolean delete(String dependentToken, Authentication authentication) {
    return isAdminOrOwner(dependentToken, authentication);
  }

  public boolean restore(String dependentToken, Authentication authentication) {
    return isAdminOrOwner(dependentToken, authentication);
  }

  private boolean isAdminOrOwner(String dependentToken, Authentication authentication) {
    return SecurityHelper.isAdmin(authentication)
        || (SecurityHelper.isClient(authentication)
            && SecurityHelper.getCallerUid(authentication)
                .map(uid -> isOwnerOrRefusedByTheService(dependentToken, uid))
                .orElse(false));
  }

  // The service has its own answers for a missing dependent and for a client without a profile,
  // and requires the profile before it reads or writes anything.
  private boolean isOwnerOrRefusedByTheService(String dependentToken, String uid) {
    Optional<String> owner = dependents.findClientUserTokenByDependentToken(dependentToken);
    return owner.isEmpty() || owner.get().equals(uid) || !clients.existsByUserToken(uid);
  }
}
