package br.com.vanep.contract.dto;

import br.com.vanep.schedule.dto.ScheduleSlotResponseDTO;
import java.util.List;
import org.jspecify.annotations.Nullable;

public record ContractItemResponseDTO(
    String token,
    @Nullable String dependentToken,
    String dependentName,
    @Nullable String schoolToken,
    String schoolName,
    @Nullable String pickupZipCode,
    String pickupStreet,
    @Nullable String pickupNumber,
    @Nullable String pickupComplement,
    @Nullable String pickupNeighborhood,
    @Nullable String pickupCityToken,
    String pickupCityName,
    List<ScheduleSlotResponseDTO> slots) {}
