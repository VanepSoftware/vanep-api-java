package br.com.vanep.drivercnh.access;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.drivercnh.repository.DriverCnhRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class DriverCnhAccess {

  private final DriverCnhRepository cnhs;

  public DriverCnhAccess(DriverCnhRepository cnhs) {
    this.cnhs = cnhs;
  }

  public boolean show(String cnhToken, Authentication authentication) {
    return isAdminOrOwner(cnhToken, authentication);
  }

  public boolean update(String cnhToken, Authentication authentication) {
    return isAdminOrOwner(cnhToken, authentication);
  }

  public boolean delete(String cnhToken, Authentication authentication) {
    return isAdminOrOwner(cnhToken, authentication);
  }

  public boolean restore(String cnhToken, Authentication authentication) {
    return isAdminOrOwner(cnhToken, authentication);
  }

  private boolean isAdminOrOwner(String cnhToken, Authentication authentication) {
    return SecurityHelper.isAdmin(authentication)
        || (SecurityHelper.isDriver(authentication) && isOwner(cnhToken, authentication));
  }

  private boolean isOwner(String cnhToken, Authentication authentication) {
    return SecurityHelper.getCallerUid(authentication)
        .flatMap(uid -> cnhs.findDriverUserTokenByCnhToken(cnhToken).map(uid::equals))
        .orElse(false);
  }
}
