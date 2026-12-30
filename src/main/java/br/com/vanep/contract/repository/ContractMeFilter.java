package br.com.vanep.contract.repository;

import br.com.vanep.contract.enums.ContractMeGroup;
import org.jspecify.annotations.Nullable;

public record ContractMeFilter(
    ContractMeParty party, ContractMeGroup group, @Nullable String text) {

  public ContractMeFilter {
    text = text == null || text.isBlank() ? null : text.strip();
  }
}
