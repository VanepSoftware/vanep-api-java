package br.com.vanep.servicerequest.dto;

import br.com.vanep.shared.enums.RouteLeg;
import java.time.DayOfWeek;

public record TakenSlotResponseDTO(String dependentToken, DayOfWeek weekday, RouteLeg leg) {}
