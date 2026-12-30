package br.com.vanep.vehicledocument.access;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.vehicledocument.repository.VehicleDocumentRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class VehicleDocumentAccess {

  private final VehicleDocumentRepository documents;

  public VehicleDocumentAccess(VehicleDocumentRepository documents) {
    this.documents = documents;
  }

  public boolean show(String documentToken, Authentication authentication) {
    return isAdminOrOwner(documentToken, authentication);
  }

  public boolean update(String documentToken, Authentication authentication) {
    return isAdminOrOwner(documentToken, authentication);
  }

  public boolean delete(String documentToken, Authentication authentication) {
    return isAdminOrOwner(documentToken, authentication);
  }

  private boolean isAdminOrOwner(String documentToken, Authentication authentication) {
    return SecurityHelper.isAdmin(authentication)
        || (SecurityHelper.isDriver(authentication) && isOwner(documentToken, authentication));
  }

  private boolean isOwner(String documentToken, Authentication authentication) {
    return SecurityHelper.getCallerUid(authentication)
        .flatMap(
            uid -> documents.findDriverUserTokenByDocumentToken(documentToken).map(uid::equals))
        .orElse(false);
  }
}
