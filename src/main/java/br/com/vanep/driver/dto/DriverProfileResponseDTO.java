package br.com.vanep.driver.dto;

import br.com.vanep.driveroccupancy.dto.ShiftVacancyDTO;
import br.com.vanep.driverrating.dto.DriverRatingStarCountDTO;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import org.jspecify.annotations.Nullable;

// What any signed-in user may see of an approved driver: never CPF, CNPJ, email or address.
public record DriverProfileResponseDTO(
    String token,
    String name,
    @Nullable String phone,
    @Nullable String photo,
    @Nullable BigDecimal rating,
    long ratingCount,
    String bio,
    Integer experienceYears,
    boolean available,
    boolean verified,
    @Nullable LocalTime workStartTime,
    @Nullable LocalTime workEndTime,
    List<DayOfWeek> workDays,
    @Nullable Integer waitToleranceMinutes,
    List<String> serviceAreas,
    List<DriverProfileVehicleResponseDTO> vehicles,
    List<ShiftVacancyDTO> shiftVacancies,
    List<DriverRatingStarCountDTO> ratingBreakdown,
    List<DriverProfileRatingResponseDTO> ratings) {
  public DriverProfileResponseDTO {
    workDays = workDays == null ? List.of() : List.copyOf(workDays);
    serviceAreas = serviceAreas == null ? List.of() : List.copyOf(serviceAreas);
    vehicles = vehicles == null ? List.of() : List.copyOf(vehicles);
    shiftVacancies = shiftVacancies == null ? List.of() : List.copyOf(shiftVacancies);
    ratingBreakdown = ratingBreakdown == null ? List.of() : List.copyOf(ratingBreakdown);
    ratings = ratings == null ? List.of() : List.copyOf(ratings);
  }
}
