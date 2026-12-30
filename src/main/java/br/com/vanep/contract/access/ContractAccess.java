package br.com.vanep.contract.access;

import br.com.vanep.auth.security.SecurityHelper;
import br.com.vanep.clientdriver.access.ClientDriverAccess;
import br.com.vanep.contract.repository.ContractRepository;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component
public class ContractAccess {

  private final ContractRepository contracts;
  private final ClientDriverAccess links;

  public ContractAccess(ContractRepository contracts, ClientDriverAccess links) {
    this.contracts = contracts;
    this.links = links;
  }

  public boolean show(String contractToken, Authentication authentication) {
    return SecurityHelper.isAdmin(authentication) || isParty(contractToken, authentication);
  }

  // Only the parties: support never forwards a signing link (S5).
  public boolean showSignatureLink(String contractToken, Authentication authentication) {
    return isParty(contractToken, authentication);
  }

  public boolean refuse(String contractToken, Authentication authentication) {
    return isParty(contractToken, authentication);
  }

  public boolean showCredentials(String contractToken, Authentication authentication) {
    return isParty(contractToken, authentication);
  }

  private boolean isParty(String contractToken, Authentication authentication) {
    return contracts
        .findClientDriverTokenByToken(contractToken)
        .map(linkToken -> links.isParty(linkToken, authentication))
        .orElse(false);
  }
}
