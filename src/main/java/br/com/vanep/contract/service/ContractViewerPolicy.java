package br.com.vanep.contract.service;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.contract.enums.ContractViewer;
import org.springframework.security.core.Authentication;

public final class ContractViewerPolicy {

  private ContractViewerPolicy() {}

  // An unknown caller falls back to the client, who sees the least.
  public static ContractViewer resolve(Authentication authentication) {
    if (SecurityHelper.isAdmin(authentication)) {
      return ContractViewer.ADMIN_WITH_DIAGNOSTICS;
    }
    return SecurityHelper.isDriver(authentication) ? ContractViewer.DRIVER : ContractViewer.CLIENT;
  }
}
