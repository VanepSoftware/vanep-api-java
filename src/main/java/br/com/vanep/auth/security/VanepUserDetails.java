package br.com.vanep.auth.security;

import br.com.vanep.user.model.UserModel;
import java.io.Serial;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;

public final class VanepUserDetails extends User {

  @Serial private static final long serialVersionUID = 1L;

  private final @Nullable String userToken;

  public VanepUserDetails(
      String username,
      @Nullable String password,
      @Nullable String userToken,
      boolean enabled,
      boolean accountNonLocked,
      Collection<? extends GrantedAuthority> authorities) {
    this(username, password, userToken, enabled, true, true, accountNonLocked, authorities);
  }

  public VanepUserDetails(
      String username,
      @Nullable String password,
      @Nullable String userToken,
      boolean enabled,
      boolean accountNonExpired,
      boolean credentialsNonExpired,
      boolean accountNonLocked,
      Collection<? extends GrantedAuthority> authorities) {
    super(
        username,
        password,
        enabled,
        accountNonExpired,
        credentialsNonExpired,
        accountNonLocked,
        authorities);
    this.userToken = userToken;
  }

  public @Nullable String getUserToken() {
    return userToken;
  }

  public VanepUserDetails withPassword(String password) {
    return new VanepUserDetails(
        getUsername(),
        password,
        userToken,
        isEnabled(),
        isAccountNonExpired(),
        isCredentialsNonExpired(),
        isAccountNonLocked(),
        getAuthorities());
  }

  public static Authentication authenticatedFor(UserModel user) {
    VanepUserDetails details =
        new VanepUserDetails(
            user.getEmail(),
            "",
            Objects.requireNonNull(user.getToken(), "user.token must not be null"),
            user.isVerified(),
            true,
            List.of(new SimpleGrantedAuthority("ROLE_" + user.getType().name())));
    details.eraseCredentials();
    return UsernamePasswordAuthenticationToken.authenticated(
        details, null, details.getAuthorities());
  }
}
