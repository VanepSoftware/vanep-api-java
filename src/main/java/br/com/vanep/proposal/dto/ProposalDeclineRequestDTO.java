package br.com.vanep.proposal.dto;

import br.com.vanep.proposal.enums.ProposalDeclineReason;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

public record ProposalDeclineRequestDTO(
    @NotNull(message = "{proposal.decline.reason.required}") ProposalDeclineReason reason,
    @Size(max = 500, message = "{proposal.decline.note.too_long}") @Nullable String note) {}
