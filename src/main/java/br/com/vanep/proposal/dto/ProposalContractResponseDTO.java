package br.com.vanep.proposal.dto;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.enums.ContractCancelReason;
import org.jspecify.annotations.Nullable;

public record ProposalContractResponseDTO(
    String token, ContractStatus status, @Nullable ContractCancelReason cancelReason) {}
