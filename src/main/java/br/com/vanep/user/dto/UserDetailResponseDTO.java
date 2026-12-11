package br.com.vanep.user.dto;

import br.com.vanep.user.enums.UserType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

public record UserDetailResponseDTO(
    String token,
    String name,
    String email,
    UserType type,
    @Nullable String accountStatus,
    Instant createdAt,
    @Nullable String phone,
    String document,
    @Nullable LocalDate birthDate,
    List<UserLinkResponseDTO> links) {}
