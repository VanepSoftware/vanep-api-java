package br.com.vanep.contract.enums;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;

// SUPERSEDED belongs to no group: a replaced contract never shows up in "my contracts".
public enum ContractMeGroup {
  PENDING(EnumSet.of(ContractStatus.AWAITING_SIGNATURES)),
  ACTIVE(ContractStatus.SIGNED_AND_NOT_ENDED),
  CLOSED(EnumSet.of(ContractStatus.ENDED, ContractStatus.TERMINATED, ContractStatus.CANCELLED));

  private final Set<ContractStatus> statuses;

  ContractMeGroup(Set<ContractStatus> statuses) {
    this.statuses = statuses;
  }

  public Set<ContractStatus> statuses() {
    return statuses;
  }

  public boolean contains(ContractStatus status) {
    return statuses.contains(status);
  }

  public static Set<ContractStatus> allStatuses() {
    Set<ContractStatus> all = EnumSet.noneOf(ContractStatus.class);
    Arrays.stream(values()).forEach(group -> all.addAll(group.statuses));
    return all;
  }
}
