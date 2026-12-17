package br.com.vanep.user.dto;

import br.com.vanep.user.enums.UserType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Null;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;

public record UserSearchRequestDTO(
    @NotNull(message = "{user.search.page.required}")
        @Min(value = 0, message = "{user.search.page.invalid}")
        Integer page,
    @NotNull(message = "{user.search.size.required}")
        @Min(value = 1, message = "{user.search.size.invalid}")
        @Max(value = 100, message = "{user.search.size.invalid}")
        Integer size,
    @Size(max = 200, message = "{user.search.query.too_long}") @Nullable String q,
    @Nullable UserType type,
    @Null(message = "{user.search.account_status.unavailable}") @Nullable String accountStatus) {}
