package br.com.vanep.shared.access;

import org.springframework.security.core.Authentication;

/** A policy that only {@link AccessRuleCheckerTest} points to. */
class SampleAccess {

  public boolean update(String token, Authentication authentication) {
    return false;
  }

  public String describe(String token, Authentication authentication) {
    return token;
  }
}
