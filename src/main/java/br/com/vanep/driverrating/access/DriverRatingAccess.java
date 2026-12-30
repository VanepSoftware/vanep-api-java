package br.com.vanep.driverrating.access;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.driverrating.repository.DriverRatingRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class DriverRatingAccess {

  private final DriverRatingRepository ratings;

  public DriverRatingAccess(DriverRatingRepository ratings) {
    this.ratings = ratings;
  }

  public boolean show(String ratingToken, Authentication authentication) {
    return isAdminOrOwner(ratingToken, authentication);
  }

  private boolean isAdminOrOwner(String ratingToken, Authentication authentication) {
    return SecurityHelper.isAdmin(authentication)
        || (SecurityHelper.isClient(authentication) && isOwner(ratingToken, authentication));
  }

  private boolean isOwner(String ratingToken, Authentication authentication) {
    return SecurityHelper.getCallerUid(authentication)
        .flatMap(uid -> ratings.findClientUserTokenByRatingToken(ratingToken).map(uid::equals))
        .orElse(false);
  }
}
