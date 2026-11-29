package br.com.vanep.driver.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.LocalTime;
import java.util.List;

public record DriverUpdateRequestDTO(
    String bio,
    String cnpj,
    @Min(value = 0, message = "{driver.experienceYears.min}") Integer experienceYears,
    LocalTime workStartTime,
    LocalTime workEndTime,
    List<String> workDays,
    @Min(value = 0, message = "{driver.waitToleranceMinutes.min}") Integer waitToleranceMinutes,
    @NotNull(message = "{driver.available.required}") Boolean available) {}
