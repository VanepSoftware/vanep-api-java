package br.com.vanep.contract.dto;

import br.com.vanep.contract.model.ContractItemModel.Snapshot;
import org.jspecify.annotations.Nullable;

public record ContractDependentDTO(Long contractId, Long dependentId, @Nullable String name) {

  public ContractDependentDTO(Long contractId, Long dependentId, @Nullable Snapshot snapshot) {
    this(
        contractId,
        dependentId,
        snapshot != null && snapshot.dependent() != null ? snapshot.dependent().name() : null);
  }
}
