package br.com.vanep.proposal.dto;

import br.com.vanep.proposal.enums.ProposalAdjustmentField;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

public record ProposalAdjustmentRequestDTO(
    @NotNull(message = "{proposal.adjustment.field.required}") ProposalAdjustmentField field,
    @Valid @Nullable ProposalAdjustmentSuggestionDTO suggestion,
    @Size(max = 500, message = "{proposal.adjustment.note.too_long}") @Nullable String note) {}
