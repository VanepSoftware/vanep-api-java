package br.com.vanep.contract.dto;

import org.jspecify.annotations.Nullable;

// The van as the two parties of the contract see it, so it has the plate the public profile hides.
public record ContractVehicleResponseDTO(
    String plate,
    String brand,
    String model,
    @Nullable Integer manufactureYear,
    String color,
    @Nullable String photoFront,
    @Nullable String photoSide) {}
