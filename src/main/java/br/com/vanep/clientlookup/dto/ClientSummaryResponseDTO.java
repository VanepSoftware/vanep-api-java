package br.com.vanep.clientlookup.dto;

import br.com.vanep.clientlookup.enums.ClientContractState;
import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

public record ClientSummaryResponseDTO(
    String token,
    String name,
    String email,
    List<ClientSummaryDependentDTO> dependents,
    @Nullable String cityName,
    @Nullable String stateUf,
    ClientContractState contractState,
    Instant createdAt) {}
