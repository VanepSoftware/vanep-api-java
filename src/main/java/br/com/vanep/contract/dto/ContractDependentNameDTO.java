package br.com.vanep.contract.dto;

import br.com.vanep.contract.model.ContractItemModel.Snapshot;
import org.jspecify.annotations.Nullable;

public record ContractDependentNameDTO(Long contractId, @Nullable String name) {

  public ContractDependentNameDTO(Long contractId, @Nullable Snapshot snapshot) {
    this(
        contractId,
        snapshot != null && snapshot.dependent() != null ? snapshot.dependent().name() : null);
  }
}
