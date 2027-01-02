package br.com.vanep.auth.oauth;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Ends a user's logins by deleting the stored authorizations their refresh tokens depend on. */
@Component
public class UserSessionRevoker {

  // The user is matched by the token inside the stored principal: principal_name holds the e-mail
  // of the sign-in, which goes stale when the account changes it.
  private static final String DELETE_OTHER_SESSIONS =
      """
      delete from oauth2_authorization
      where position(? in attributes) > 0
        and (access_token_value is null or access_token_value <> ?)
      """;

  private final JdbcTemplate jdbc;

  public UserSessionRevoker(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public void revokeOthers(String userToken, String currentAccessToken) {
    jdbc.update(DELETE_OTHER_SESSIONS, userToken, currentAccessToken);
  }
}
