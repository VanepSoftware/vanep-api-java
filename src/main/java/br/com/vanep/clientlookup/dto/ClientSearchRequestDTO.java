package br.com.vanep.clientlookup.dto;

import br.com.vanep.clientlookup.enums.ClientContractState;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Set;
import org.jspecify.annotations.Nullable;

public record ClientSearchRequestDTO(
    @NotNull(message = "{client.search.page.required}")
        @Min(value = 0, message = "{client.search.page.invalid}")
        @Max(value = 1_000_000, message = "{client.search.page.invalid}")
        Integer page,
    @NotNull(message = "{client.search.size.required}")
        @Min(value = 1, message = "{client.search.size.invalid}")
        @Max(value = 100, message = "{client.search.size.invalid}")
        Integer size,
    @Size(max = 100, message = "{client.search.query.too_long}") @Nullable String q,
    @Nullable Set<ClientContractState> contractStates,
    @Nullable Instant createdFrom) {}
