package br.com.vanep.clientrating.access;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.clientrating.repository.ClientRatingRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class ClientRatingAccess {

  private final ClientRatingRepository ratings;

  public ClientRatingAccess(ClientRatingRepository ratings) {
    this.ratings = ratings;
  }

  public boolean delete(String ratingToken, Authentication authentication) {
    return isAdminOrOwner(ratingToken, authentication);
  }

  private boolean isAdminOrOwner(String ratingToken, Authentication authentication) {
    return SecurityHelper.isAdmin(authentication)
        || (SecurityHelper.isDriver(authentication) && isOwner(ratingToken, authentication));
  }

  private boolean isOwner(String ratingToken, Authentication authentication) {
    return SecurityHelper.getCallerUid(authentication)
        .flatMap(uid -> ratings.findDriverUserTokenByRatingToken(ratingToken).map(uid::equals))
        .orElse(false);
  }
}
