package br.com.vanep.proposal.dto;

import br.com.vanep.schooltransportcredential.enums.CredentialRequirement;

// inReview: only Vanep's review is missing; otherwise the driver has to send or renew it.
public record PendingCredentialResponseDTO(CredentialRequirement requirement, boolean inReview) {}
