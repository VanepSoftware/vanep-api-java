package br.com.vanep.trip.access;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.trip.repository.TripRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class TripAccess {

  private final TripRepository trips;

  public TripAccess(TripRepository trips) {
    this.trips = trips;
  }

  public boolean show(String tripToken, Authentication authentication) {
    return isAdminOrOwner(tripToken, authentication);
  }

  public boolean update(String tripToken, Authentication authentication) {
    return isAdminOrOwner(tripToken, authentication);
  }

  private boolean isAdminOrOwner(String tripToken, Authentication authentication) {
    return SecurityHelper.isAdmin(authentication)
        || (SecurityHelper.isDriver(authentication) && isOwner(tripToken, authentication));
  }

  private boolean isOwner(String tripToken, Authentication authentication) {
    return SecurityHelper.getCallerUid(authentication)
        .flatMap(uid -> trips.findDriverUserTokenByTripToken(tripToken).map(uid::equals))
        .orElse(false);
  }
}
