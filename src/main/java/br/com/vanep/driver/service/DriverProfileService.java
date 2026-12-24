package br.com.vanep.driver.service;

import br.com.vanep.driver.DriverRepository;
import br.com.vanep.driver.dto.DriverProfileRatingResponseDTO;
import br.com.vanep.driver.dto.DriverProfileResponseDTO;
import br.com.vanep.driver.mapper.DriverMapper;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.driveroccupancy.service.DriverOccupancyService;
import br.com.vanep.driverrating.repository.DriverRatingRepository;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.vehicle.model.VehicleModel;
import br.com.vanep.vehicle.repository.VehicleRepository;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DriverProfileService {

  static final int RATING_PREVIEW_SIZE = 5;

  private final DriverRepository drivers;
  private final VehicleRepository vehicles;
  private final DriverSearchService searchService;
  private final DriverRatingRepository ratings;
  private final DriverOccupancyService occupancy;
  private final DriverMapper mapper;

  public DriverProfileService(
      DriverRepository drivers,
      VehicleRepository vehicles,
      DriverSearchService searchService,
      DriverRatingRepository ratings,
      DriverOccupancyService occupancy,
      DriverMapper mapper) {
    this.drivers = drivers;
    this.vehicles = vehicles;
    this.searchService = searchService;
    this.ratings = ratings;
    this.occupancy = occupancy;
    this.mapper = mapper;
  }

  // A driver the search would not show is not found here either, so the profile never
  // reveals a pending, rejected or inactive account.
  @Transactional(readOnly = true)
  public DriverProfileResponseDTO findProfile(String token) {
    DriverModel driver = findSearchableDriver(token);
    List<String> serviceAreas =
        searchService
            .findAreaNames(List.of(driver.getId()))
            .getOrDefault(driver.getId(), List.of());
    List<VehicleModel> activeVans = vehicles.findActiveWithPhotosByDriverId(driver.getId());
    return mapper.toProfile(
        driver,
        serviceAreas,
        activeVans,
        occupancy.findOpenSeats(driver, activeVans, LocalDate.now(TripService.SERVICE_ZONE)),
        ratings.countByStarsForDriver(driver.getId()),
        ratings
            .findNewestByDriverId(driver.getId(), PageRequest.of(0, RATING_PREVIEW_SIZE))
            .getContent());
  }

  @Transactional(readOnly = true)
  public Page<DriverProfileRatingResponseDTO> findRatings(String token, Pageable pageable) {
    DriverModel driver = findSearchableDriver(token);
    return ratings
        .findNewestByDriverId(
            driver.getId(), PageRequest.of(pageable.getPageNumber(), pageable.getPageSize()))
        .map(mapper::toProfileRating);
  }

  DriverModel findSearchableDriver(String token) {
    return drivers
        .findSearchableByToken(token)
        .orElseThrow(() -> ApiProblemException.notFound("driver.not_found"));
  }
}
