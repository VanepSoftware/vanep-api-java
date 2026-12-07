package br.com.vanep.contractdocument.enums;

import br.com.vanep.user.enums.UserType;
import java.util.Set;

public enum ContractRefusalReason {
  FOUND_ANOTHER_TRANSPORT(UserType.CLIENT),
  NO_LONGER_NEEDED(UserType.CLIENT),
  DISAGREE_WITH_TERMS(UserType.CLIENT),
  WRONG_CONTRACT_DATA(UserType.CLIENT, UserType.DRIVER),
  NO_SEATS(UserType.DRIVER),
  CANNOT_SERVE_ROUTE(UserType.DRIVER),
  OTHER(UserType.CLIENT, UserType.DRIVER);

  private final Set<UserType> roles;

  ContractRefusalReason(UserType... roles) {
    this.roles = Set.of(roles);
  }

  public boolean isAllowedFor(UserType role) {
    return roles.contains(role);
  }
}
