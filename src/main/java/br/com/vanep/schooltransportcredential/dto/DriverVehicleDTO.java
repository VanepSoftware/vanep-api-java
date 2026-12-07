package br.com.vanep.schooltransportcredential.dto;

import org.jspecify.annotations.Nullable;

public record DriverVehicleDTO(Long driverId, @Nullable Long vehicleId) {}
