package br.com.vanep.contractsignature.dto;

import br.com.vanep.contractdocument.enums.ContractRefusalReason;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ContractRefusalRequestDTO(
    @NotNull(message = "{contract.refusal.reason.required}") ContractRefusalReason reason,
    @Size(max = 280, message = "{contract.refusal.note.too_long}") String note) {}
