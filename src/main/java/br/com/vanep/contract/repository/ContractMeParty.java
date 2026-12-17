package br.com.vanep.contract.repository;

import br.com.vanep.user.enums.UserType;

public record ContractMeParty(UserType type, Long userId) {

  public ContractMeParty {
    if (type != UserType.CLIENT && type != UserType.DRIVER) {
      throw new IllegalArgumentException("Only a client or a driver is a party of a contract");
    }
  }

  boolean isClient() {
    return type == UserType.CLIENT;
  }
}
