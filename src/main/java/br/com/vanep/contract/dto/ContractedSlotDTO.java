package br.com.vanep.contract.dto;

import br.com.vanep.shared.enums.RouteLeg;
import java.time.DayOfWeek;
import java.time.LocalDate;

public record ContractedSlotDTO(
    Long dependentId, DayOfWeek weekday, RouteLeg leg, LocalDate endsOn) {

  public DependentSlotDTO slot() {
    return new DependentSlotDTO(dependentId, weekday, leg);
  }
}
