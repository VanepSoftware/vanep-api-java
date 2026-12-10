package br.com.vanep.contract.dto;

import br.com.vanep.contract.enums.ContractStatus;
import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

// One child's view of the active contract. Amounts and the signed document stay out: they cover
// every child of the contract and carry the owner's personal data.
public record DependentContractDTO(
    ContractStatus status,
    String driverName,
    @Nullable String vehicleToken,
    LocalDate startsOn,
    LocalDate endsOn,
    ContractItemResponseDTO item) {}
