package br.com.vanep.contract.dto;

import br.com.vanep.shared.enums.RouteLeg;
import java.time.DayOfWeek;

public record DependentSlotDTO(Long dependentId, DayOfWeek weekday, RouteLeg leg) {}
