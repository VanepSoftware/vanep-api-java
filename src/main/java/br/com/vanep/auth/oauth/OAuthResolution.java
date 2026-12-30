package br.com.vanep.auth.oauth;

import br.com.vanep.user.enums.AuthProvider;
import br.com.vanep.user.model.UserModel;
import org.jspecify.annotations.Nullable;

public record OAuthResolution(
    boolean registered,
    @Nullable UserModel user,
    @Nullable AuthProvider provider,
    @Nullable String providerUid,
    @Nullable String email,
    @Nullable String name) {

  public static OAuthResolution registered(UserModel user) {
    return new OAuthResolution(true, user, null, null, null, null);
  }

  public static OAuthResolution pending(
      AuthProvider provider, String providerUid, @Nullable String email, @Nullable String name) {
    return new OAuthResolution(false, null, provider, providerUid, email, name);
  }
}
