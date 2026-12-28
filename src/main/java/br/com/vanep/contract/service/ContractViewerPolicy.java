package br.com.vanep.contract.controller;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.contract.enums.ContractViewer;
import org.springframework.security.core.Authentication;

public final class ContractViewerResolver {

  private ContractViewerResolver() {}

  // An unknown caller falls back to the client, who sees the least.
  public static ContractViewer resolve(Authentication authentication) {
    if (SecurityHelper.hasAuthority(authentication, "show_contract")) {
      return ContractViewer.ADMIN_WITH_DIAGNOSTICS;
    }
    if (SecurityHelper.hasAuthority(authentication, "ROLE_ADMIN")) {
      return ContractViewer.ADMIN;
    }
    return SecurityHelper.hasAuthority(authentication, "ROLE_DRIVER")
        ? ContractViewer.DRIVER
        : ContractViewer.CLIENT;
  }
}
