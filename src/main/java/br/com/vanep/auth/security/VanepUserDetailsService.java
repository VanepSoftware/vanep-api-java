package br.com.vanep.auth.security;

import br.com.vanep.auth.web.RegistrationService;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.repository.UserRepository;
import java.util.List;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class VanepUserDetailsService implements UserDetailsService {

  private final UserRepository users;
  private final LoginAttemptService loginAttempts;

  public VanepUserDetailsService(UserRepository users, LoginAttemptService loginAttempts) {
    this.users = users;
    this.loginAttempts = loginAttempts;
  }

  @Override
  public UserDetails loadUserByUsername(String email) {
    String normalized = RegistrationService.normalizeEmail(email);
    String lookupEmail = normalized == null ? "" : normalized;
    // Checked before the lookup so a locked e-mail answers the same way whether or not an
    // account exists: DaoAuthenticationProvider hides UsernameNotFoundException, not this one.
    if (loginAttempts.isBlocked(lookupEmail)) {
      throw new LockedException("Too many failed attempts for " + lookupEmail);
    }
    UserModel user =
        users
            .findByEmail(lookupEmail)
            .or(() -> users.findFirstByEmailIgnoreCase(lookupEmail))
            .orElseThrow(() -> new UsernameNotFoundException("Account not found: " + lookupEmail));

    if (user.getPassword() == null || user.getPassword().isBlank()) {
      throw new UsernameNotFoundException("Account without a local password: " + lookupEmail);
    }

    return new VanepUserDetails(
        user.getEmail(),
        user.getPassword(),
        user.getToken(),
        user.isVerified(),
        !loginAttempts.isBlocked(user.getEmail()),
        List.of(new SimpleGrantedAuthority("ROLE_" + user.getType().name())));
  }
}
