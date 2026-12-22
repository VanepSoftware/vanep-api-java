package br.com.vanep.contract.dto;

import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.schedule.dto.ScheduleSlotResponseDTO;
import java.util.List;
import org.jspecify.annotations.Nullable;

public record ContractItemResponseDTO(
    String token,
    @Nullable String dependentToken,
    String dependentName,
    @Nullable Integer dependentAge,
    @Nullable String schoolToken,
    String schoolName,
    @Nullable AddressResponseDTO schoolAddress,
    @Nullable String pickupZipCode,
    String pickupStreet,
    @Nullable String pickupNumber,
    @Nullable String pickupComplement,
    @Nullable String pickupNeighborhood,
    @Nullable String pickupCityToken,
    String pickupCityName,
    @Nullable String pickupStateUf,
    List<ScheduleSlotResponseDTO> slots) {}
