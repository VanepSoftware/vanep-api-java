package br.com.vanep.vehicle.access;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.vehicle.repository.VehicleRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class VehicleAccess {

  private final VehicleRepository vehicles;

  public VehicleAccess(VehicleRepository vehicles) {
    this.vehicles = vehicles;
  }

  public boolean show(String vehicleToken, Authentication authentication) {
    return isAdminOrOwner(vehicleToken, authentication);
  }

  public boolean update(String vehicleToken, Authentication authentication) {
    return isAdminOrOwner(vehicleToken, authentication);
  }

  public boolean delete(String vehicleToken, Authentication authentication) {
    return isAdminOrOwner(vehicleToken, authentication);
  }

  public boolean restore(String vehicleToken, Authentication authentication) {
    return isAdminOrOwner(vehicleToken, authentication);
  }

  // Any signed-in user may see what the driver search shows.
  public boolean showPhoto(String vehicleToken, Authentication authentication) {
    return isAdminOrOwner(vehicleToken, authentication)
        || vehicles.existsOfSearchableDriverByToken(vehicleToken);
  }

  private boolean isAdminOrOwner(String vehicleToken, Authentication authentication) {
    return SecurityHelper.isAdmin(authentication)
        || (SecurityHelper.isDriver(authentication) && isOwner(vehicleToken, authentication));
  }

  private boolean isOwner(String vehicleToken, Authentication authentication) {
    return SecurityHelper.getCallerUid(authentication)
        .flatMap(uid -> vehicles.findDriverUserTokenByVehicleToken(vehicleToken).map(uid::equals))
        .orElse(false);
  }
}
