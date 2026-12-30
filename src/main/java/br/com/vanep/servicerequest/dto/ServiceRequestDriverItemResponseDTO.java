package br.com.vanep.servicerequest.dto;

import br.com.vanep.address.dto.AddressResponseDTO;
import java.util.List;
import org.jspecify.annotations.Nullable;

public record ServiceRequestDriverItemResponseDTO(
    @Nullable String dependentToken,
    @Nullable String dependentFirstName,
    @Nullable Integer dependentAge,
    String schoolName,
    @Nullable AddressResponseDTO schoolAddress,
    String pickupCityName,
    String pickupStateUf,
    @Nullable String pickupNeighborhood,
    List<ServiceRequestDayResponseDTO> days) {}
