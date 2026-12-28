package br.com.vanep.driver.dto;

import br.com.vanep.driver.model.DriverModel;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalTime;
import java.util.List;

public record DriverUpdateRequestDTO(
    @NotBlank(message = "{driver.display_name.required}")
        @Size(max = DriverModel.DISPLAY_NAME_MAX, message = "{driver.display_name.too_long}")
        String displayName,
    String bio,
    String cnpj,
    @Min(value = 0, message = "{driver.experienceYears.min}") Integer experienceYears,
    LocalTime workStartTime,
    LocalTime workEndTime,
    List<String> workDays,
    @Min(value = 0, message = "{driver.waitToleranceMinutes.min}") Integer waitToleranceMinutes,
    @NotNull(message = "{driver.available.required}") Boolean available) {}
