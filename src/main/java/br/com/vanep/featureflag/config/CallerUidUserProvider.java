package br.com.vanep.featureflag.config;

import br.com.vanep.auth.security.SecurityHelper;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.togglz.core.user.FeatureUser;
import org.togglz.core.user.SimpleFeatureUser;
import org.togglz.core.user.UserProvider;

public class CallerUidUserProvider implements UserProvider {

  @Override
  public @Nullable FeatureUser getCurrentUser() {
    return Optional.ofNullable(SecurityContextHolder.getContext().getAuthentication())
        .flatMap(SecurityHelper::getCallerUid)
        .map(uid -> new SimpleFeatureUser(uid, false))
        .orElse(null);
  }
}
