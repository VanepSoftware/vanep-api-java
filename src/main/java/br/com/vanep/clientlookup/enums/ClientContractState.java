package br.com.vanep.clientlookup.enums;

import br.com.vanep.contract.enums.ContractStatus;
import java.util.Collection;
import java.util.Collections;

public enum ClientContractState {
  CONTRACTED,
  SIGNING,
  ENDED,
  NONE;

  public static ClientContractState deriveFrom(Collection<ContractStatus> statuses) {
    if (statuses.isEmpty()) {
      return NONE;
    }
    if (!Collections.disjoint(statuses, ContractStatus.SIGNED_AND_NOT_ENDED)) {
      return CONTRACTED;
    }
    return statuses.contains(ContractStatus.AWAITING_SIGNATURES) ? SIGNING : ENDED;
  }
}
