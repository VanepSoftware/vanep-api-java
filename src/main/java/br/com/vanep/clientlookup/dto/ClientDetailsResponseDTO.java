package br.com.vanep.clientlookup.dto;

import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.contractreadiness.dto.ContractReadinessMissingDTO;
import br.com.vanep.user.enums.Gender;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

public record ClientDetailsResponseDTO(
    String token,
    String name,
    String email,
    boolean emailVerified,
    @Nullable String phone,
    @Nullable String document,
    @Nullable LocalDate birthDate,
    @Nullable Gender gender,
    @Nullable AddressResponseDTO address,
    @Nullable Instant lastLoginAt,
    @Nullable Instant termsAcceptedAt,
    Instant createdAt,
    List<ContractReadinessMissingDTO> missing,
    List<ClientDetailsDependentDTO> dependents,
    List<ClientDetailsContractDTO> contracts,
    List<ClientDetailsDriverDTO> drivers) {}
