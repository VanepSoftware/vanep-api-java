package br.com.vanep.schooltransportcredential.dto;

import java.time.LocalDate;
import java.util.List;

// The credentials of the driver and the van that serve a contract, never their numbers or files.
public record ContractCredentialsResponseDTO(
    LocalDate date,
    List<CredentialStatusDTO> driverRequirements,
    List<CredentialStatusDTO> vehicleRequirements) {}
