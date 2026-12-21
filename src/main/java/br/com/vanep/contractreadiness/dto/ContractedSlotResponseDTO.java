package br.com.vanep.contractreadiness.dto;

import br.com.vanep.shared.enums.RouteLeg;
import java.time.DayOfWeek;
import java.time.LocalDate;

public record ContractedSlotResponseDTO(
    String dependentToken, DayOfWeek weekday, RouteLeg leg, LocalDate endsOn) {}
