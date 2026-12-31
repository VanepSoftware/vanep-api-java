package br.com.vanep.clientlookup.dto;

import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.clientlookup.enums.ClientContractState;
import br.com.vanep.dependent.dto.DependentSchoolDTO;
import br.com.vanep.dependent.dto.DependentSchoolDayResponseDTO;
import br.com.vanep.user.enums.Gender;
import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

public record ClientDetailsDependentDTO(
    String token,
    String name,
    boolean isSelf,
    @Nullable LocalDate birthDate,
    @Nullable Gender gender,
    @Nullable String document,
    @Nullable String phone,
    @Nullable String email,
    @Nullable DependentSchoolDTO school,
    @Nullable AddressResponseDTO address,
    List<DependentSchoolDayResponseDTO> schoolDays,
    ClientContractState contractState) {}
