package br.com.vanep.schooltransportcredential.dto;

import br.com.vanep.schooltransportcredential.enums.CredentialRequirement;
import br.com.vanep.schooltransportcredential.enums.CredentialState;

/**
 * Only the state goes to the guardian: a validity date says more than needed (a driver licence's
 * term even hints at the driver's age).
 */
public record CredentialStatusDTO(CredentialRequirement requirement, CredentialState state) {}
