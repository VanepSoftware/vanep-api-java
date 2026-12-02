package br.com.vanep.contract.dto;

import java.util.Map;

public record ContractTokensDTO(
    Map<Long, String> dependents,
    Map<Long, String> schools,
    Map<Long, String> cities,
    Map<Long, String> vehicles) {

  public String vehicleOf(Long vehicleId) {
    return vehicleId == null ? null : vehicles.get(vehicleId);
  }
}
