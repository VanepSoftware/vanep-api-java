package br.com.vanep.user.dto;

import br.com.vanep.user.enums.UserType;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

public record UserSummaryResponseDTO(
    String token,
    String name,
    String email,
    UserType type,
    @Nullable String accountStatus,
    Instant createdAt) {}
