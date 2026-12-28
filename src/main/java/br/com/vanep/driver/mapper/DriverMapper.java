package br.com.vanep.driver.mapper;

import br.com.vanep.driver.DriverApprovalStatus;
import br.com.vanep.driver.dto.DriverMeSummaryResponseDTO;
import br.com.vanep.driver.dto.DriverProfileRatingResponseDTO;
import br.com.vanep.driver.dto.DriverProfileResponseDTO;
import br.com.vanep.driver.dto.DriverProfileVehicleResponseDTO;
import br.com.vanep.driver.dto.DriverResponseDTO;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.driveroccupancy.dto.ShiftVacancyDTO;
import br.com.vanep.driverrating.dto.DriverRatingStarCountDTO;
import br.com.vanep.driverrating.model.DriverRatingModel;
import br.com.vanep.media.web.MediaUrl;
import br.com.vanep.user.dto.UserMeResponseDTO;
import br.com.vanep.vehicle.mapper.VehiclePhotoUrls;
import br.com.vanep.vehicle.model.VehicleModel;
import java.time.DayOfWeek;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

@Component
public class DriverMapper {
  public DriverResponseDTO toResponse(DriverModel driver) {
    return new DriverResponseDTO(
        driver.getToken(),
        driver.getUser().getName(),
        driver.getDisplayName(),
        driver.getUser().getEmail(),
        driver.getUser().getPhone(),
        driver.getUser().getDocument(),
        photoUrl(driver),
        driver.getRating(),
        driver.getBio(),
        driver.getCnpj(),
        driver.getExperienceYears(),
        driver.getWorkStartTime(),
        driver.getWorkEndTime(),
        driver.getWorkDays(),
        driver.getWaitToleranceMinutes(),
        driver.getApprovalStatus(),
        driver.isActive(),
        driver.isAvailable(),
        driver.getCreatedAt(),
        driver.getUpdatedAt());
  }

  public DriverMeSummaryResponseDTO toMeSummary(
      DriverModel driver, long ratingCount, UserMeResponseDTO user) {
    return new DriverMeSummaryResponseDTO(
        driver.getToken(),
        driver.getDisplayName(),
        photoUrl(driver),
        driver.getRating(),
        ratingCount,
        driver.getApprovalStatus(),
        driver.isAvailable(),
        driver.isActive(),
        driver.getExperienceYears(),
        user);
  }

  public DriverProfileResponseDTO toProfile(
      DriverModel driver,
      List<String> serviceAreas,
      List<VehicleModel> vehicles,
      List<ShiftVacancyDTO> shiftVacancies,
      List<DriverRatingStarCountDTO> starCounts,
      List<DriverRatingModel> newestRatings) {
    return new DriverProfileResponseDTO(
        driver.getToken(),
        driver.getDisplayName(),
        driver.getUser().getPhone(),
        photoUrl(driver),
        driver.getRating(),
        starCounts.stream().mapToLong(DriverRatingStarCountDTO::count).sum(),
        driver.getBio(),
        driver.getExperienceYears(),
        driver.isAvailable(),
        driver.getApprovalStatus() == DriverApprovalStatus.APPROVED,
        driver.getWorkStartTime(),
        driver.getWorkEndTime(),
        toWorkDays(driver.getWorkDays()),
        driver.getWaitToleranceMinutes(),
        serviceAreas,
        vehicles.stream().map(this::toProfileVehicle).toList(),
        shiftVacancies,
        toRatingBreakdown(starCounts),
        newestRatings.stream().map(this::toProfileRating).toList());
  }

  List<DriverRatingStarCountDTO> toRatingBreakdown(List<DriverRatingStarCountDTO> starCounts) {
    Map<Integer, Long> countByStars =
        starCounts.stream()
            .collect(
                Collectors.toMap(DriverRatingStarCountDTO::stars, DriverRatingStarCountDTO::count));
    return IntStream.iterate(5, stars -> stars >= 1, stars -> stars - 1)
        .mapToObj(
            stars -> new DriverRatingStarCountDTO(stars, countByStars.getOrDefault(stars, 0L)))
        .toList();
  }

  public DriverProfileRatingResponseDTO toProfileRating(DriverRatingModel rating) {
    return new DriverProfileRatingResponseDTO(
        toPublicAuthorName(rating.getLink().getClient().getUser().getName()),
        rating.getRating(),
        rating.getComment(),
        rating.getCreatedAt());
  }

  String toPublicAuthorName(String fullName) {
    String[] names = fullName.trim().split("\\s+");
    if (names.length == 1) {
      return names[0];
    }
    String lastName = names[names.length - 1];
    return names[0] + " " + lastName.substring(0, 1).toUpperCase(Locale.ROOT) + ".";
  }

  // Work days are free text in the database; only recognized day names reach the client.
  List<DayOfWeek> toWorkDays(@Nullable List<String> workDays) {
    if (workDays == null) {
      return List.of();
    }
    return Arrays.stream(DayOfWeek.values())
        .filter(day -> workDays.stream().anyMatch(name -> namesDay(name, day)))
        .toList();
  }

  private boolean namesDay(@Nullable String name, DayOfWeek day) {
    return name != null && name.trim().equalsIgnoreCase(day.name());
  }

  DriverProfileVehicleResponseDTO toProfileVehicle(VehicleModel vehicle) {
    return new DriverProfileVehicleResponseDTO(
        vehicle.getToken(),
        vehicle.getBrand(),
        vehicle.getModel(),
        vehicle.getManufactureYear(),
        vehicle.getColor(),
        vehicle.getCapacity(),
        VehiclePhotoUrls.frontOf(vehicle),
        VehiclePhotoUrls.sideOf(vehicle));
  }

  private @Nullable String photoUrl(DriverModel driver) {
    return MediaUrl.of("/api/drivers", driver.getToken(), "photo", driver.getPhoto());
  }
}
