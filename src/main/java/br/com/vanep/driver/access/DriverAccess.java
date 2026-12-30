package br.com.vanep.driver.access;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.driver.DriverRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class DriverAccess {

  private final DriverRepository drivers;

  public DriverAccess(DriverRepository drivers) {
    this.drivers = drivers;
  }

  public boolean show(String driverToken, Authentication authentication) {
    return isAdminOrOwner(driverToken, authentication);
  }

  public boolean update(String driverToken, Authentication authentication) {
    return isAdminOrOwner(driverToken, authentication);
  }

  public boolean delete(String driverToken, Authentication authentication) {
    return isAdminOrOwner(driverToken, authentication);
  }

  // Any signed-in user may see what the driver search shows.
  public boolean showPhoto(String driverToken, Authentication authentication) {
    return isAdminOrOwner(driverToken, authentication)
        || drivers.existsSearchableByToken(driverToken);
  }

  private boolean isAdminOrOwner(String driverToken, Authentication authentication) {
    return SecurityHelper.isAdmin(authentication)
        || (SecurityHelper.isDriver(authentication) && isOwner(driverToken, authentication));
  }

  private boolean isOwner(String driverToken, Authentication authentication) {
    return SecurityHelper.getCallerUid(authentication)
        .flatMap(uid -> drivers.findUserTokenByDriverToken(driverToken).map(uid::equals))
        .orElse(false);
  }
}
