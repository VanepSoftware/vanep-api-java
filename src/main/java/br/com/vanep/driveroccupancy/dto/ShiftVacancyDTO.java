package br.com.vanep.driveroccupancy.dto;

import br.com.vanep.shared.enums.OperationShift;

/** Seats still open in a shift, added over every active van of the driver. */
public record ShiftVacancyDTO(OperationShift shift, long spots) {}
