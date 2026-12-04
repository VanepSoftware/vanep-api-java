package br.com.vanep.contract.dto;

import java.util.Map;
import org.jspecify.annotations.Nullable;

public record ContractTokensDTO(
    Map<Long, String> dependents,
    Map<Long, String> schools,
    Map<Long, String> cities,
    Map<Long, String> vehicles) {

  public @Nullable String vehicleOf(@Nullable Long vehicleId) {
    return vehicleId == null ? null : vehicles.get(vehicleId);
  }
}
