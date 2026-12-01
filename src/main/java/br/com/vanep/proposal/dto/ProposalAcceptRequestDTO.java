package br.com.vanep.proposal.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

// LGPD art. 14: accepting is the moment the child's full data and exact address reach the driver.
public record ProposalAcceptRequestDTO(
    @NotNull(message = "{proposal.accept.consent_required}")
        @AssertTrue(message = "{proposal.accept.consent_required}")
        Boolean childDataConsent) {}
