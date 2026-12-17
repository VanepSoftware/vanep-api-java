package br.com.vanep.contract.dto;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contractdocument.dto.ContractMeSignatureDTO;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

public record ContractListItemDTO(
    String token,
    ContractStatus status,
    String clientName,
    String driverName,
    List<String> dependentNames,
    LocalDate startsOn,
    LocalDate endsOn,
    @Nullable ContractMeSignatureDTO signature,
    @Nullable Instant closedAt) {}
