package br.com.vanep.contract.dto;

import br.com.vanep.contract.model.ContractItemModel;

public record ContractDependentNameDTO(Long contractId, String name) {

  public ContractDependentNameDTO(Long contractId, ContractItemModel.Snapshot snapshot) {
    this(contractId, snapshot.dependent().name());
  }
}
