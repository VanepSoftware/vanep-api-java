package br.com.vanep.contract.dto;

import br.com.vanep.contract.enums.ContractStatus;

public record ClientContractStatusDTO(Long clientId, ContractStatus status) {}
