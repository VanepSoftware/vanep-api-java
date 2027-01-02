package br.com.vanep.auth.password;

import br.com.vanep.auth.dto.PasswordChangeRequestDTO;
import br.com.vanep.auth.mail.MailService;
import br.com.vanep.auth.oauth.UserSessionRevoker;
import br.com.vanep.auth.security.LoginAttemptService;
import br.com.vanep.auth.security.UserPasswordEncoder;
import br.com.vanep.auth.security.UserPasswordService;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.user.service.UserService;
import java.util.Map;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PasswordChangeService {

  private final UserService users;
  private final UserPasswordEncoder passwordEncoder;
  private final UserPasswordService userPasswords;
  private final LoginAttemptService attempts;
  private final UserSessionRevoker sessions;
  private final MailService mail;
  private final MessageSource messages;

  public PasswordChangeService(
      UserService users,
      UserPasswordEncoder passwordEncoder,
      UserPasswordService userPasswords,
      LoginAttemptService attempts,
      UserSessionRevoker sessions,
      MailService mail,
      MessageSource messages) {
    this.users = users;
    this.passwordEncoder = passwordEncoder;
    this.userPasswords = userPasswords;
    this.attempts = attempts;
    this.sessions = sessions;
    this.mail = mail;
    this.messages = messages;
  }

  @Transactional
  public void changePassword(
      String uid, String currentAccessToken, PasswordChangeRequestDTO request) {
    UserModel user = users.requireByToken(uid);
    requireCurrentPassword(user, request.currentPassword());
    userPasswords.assignEncodedPassword(user, request.newPassword());
    sessions.revokeOthers(uid, currentAccessToken);
    notifyOwner(user);
  }

  void requireCurrentPassword(UserModel user, String currentPassword) {
    if (!user.hasPassword()) {
      throw ApiProblemException.conflict("auth.password.not_set");
    }
    // Its own counter: a stolen session must not be able to lock the owner out of the login.
    String attemptsKey = "password-change:" + user.getToken();
    if (attempts.isBlocked(attemptsKey)) {
      throw ApiProblemException.tooManyRequests("auth.password.change.locked");
    }
    if (!passwordEncoder.matches(currentPassword, user.getPassword(), user.getToken())) {
      attempts.loginFailed(attemptsKey);
      throw ApiProblemException.badRequest("auth.password.current.incorrect")
          .with("field", "currentPassword");
    }
    attempts.loginSucceeded(attemptsKey);
  }

  void notifyOwner(UserModel user) {
    String subject =
        messages.getMessage("auth.password.changed.subject", null, LocaleContextHolder.getLocale());
    mail.send(user.getEmail(), subject, "email/password-changed", Map.of("name", user.getName()));
  }
}
