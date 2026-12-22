package br.com.vanep.driverstudent.dto;

import java.time.LocalDate;
import org.jspecify.annotations.Nullable;

public record ContractStudentRowDTO(
    String itemToken,
    String contractToken,
    String dependentName,
    String dependentToken,
    String schoolToken,
    String schoolName,
    Long scheduleId,
    @Nullable Long vehicleId,
    LocalDate startsOn) {}
