package br.com.vanep.driveroccupancy.service;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.repository.ContractItemRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.driver.service.DriverService;
import br.com.vanep.driveroccupancy.dto.DriverOccupancyResponseDTO;
import br.com.vanep.driveroccupancy.dto.ShiftOccupancyDTO;
import br.com.vanep.driveroccupancy.dto.ShiftVacancyDTO;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.unlinkedpassenger.repository.UnlinkedPassengerRepository;
import br.com.vanep.vehicle.model.VehicleModel;
import br.com.vanep.vehicle.service.OwnVehicleService;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DriverOccupancyService {
  private final DriverService drivers;
  private final ContractItemRepository contractItems;
  private final UnlinkedPassengerRepository unlinkedPassengers;
  private final OwnVehicleService vehicles;

  public DriverOccupancyService(
      DriverService drivers,
      ContractItemRepository contractItems,
      UnlinkedPassengerRepository unlinkedPassengers,
      OwnVehicleService vehicles) {
    this.drivers = drivers;
    this.contractItems = contractItems;
    this.unlinkedPassengers = unlinkedPassengers;
    this.vehicles = vehicles;
  }

  static final List<ContractStatus> RIDING = List.of(ContractStatus.ACTIVE);

  // An accepted proposal holds its seat before the signatures, and a suspended one keeps it.
  static final List<ContractStatus> SEAT_HOLDING =
      List.of(
          ContractStatus.AWAITING_SIGNATURES,
          ContractStatus.SIGNED,
          ContractStatus.ACTIVE,
          ContractStatus.SUSPENDED);

  @Transactional(readOnly = true)
  public DriverOccupancyResponseDTO findMyOccupancy(
      String callerUid, String vehicleToken, @Nullable LocalDate day) {
    DriverModel driver = drivers.requireCallerDriver(callerUid);
    Long vehicleId = vehicles.findOwnVehicleId(driver, vehicleToken);
    if (day == null) {
      return findOccupancy(driver, vehicleId, LocalDate.now(TripService.SERVICE_ZONE));
    }
    return countOccupancy(driver, vehicleId, day, SEAT_HOLDING);
  }

  @Transactional(readOnly = true)
  public DriverOccupancyResponseDTO findOccupancy(
      DriverModel driver, @Nullable Long vehicleId, LocalDate today) {
    return countOccupancy(driver, vehicleId, today, RIDING);
  }

  DriverOccupancyResponseDTO countOccupancy(
      DriverModel driver, @Nullable Long vehicleId, LocalDate day, List<ContractStatus> statuses) {
    Long driverId = driver.getId();
    long contracted = contractItems.countDependents(driverId, vehicleId, day, statuses);
    long studentsWithFamily =
        contracted + unlinkedPassengers.countMergedStudents(driverId, vehicleId, day, statuses);
    long students =
        contracted + unlinkedPassengers.countStudents(driverId, vehicleId, day, statuses);
    return new DriverOccupancyResponseDTO(
        sumPassengersPerShift(
            contractItems.countPassengersByShift(driverId, vehicleId, day, statuses),
            unlinkedPassengers.countPassengersByShift(driverId, vehicleId, day, statuses)),
        students,
        studentsWithFamily);
  }

  // Families pick a van by these numbers, so a seat counts as taken from the accepted proposal
  // on, as in the van central. The seats of every van are added: the van a passenger rides is
  // not always set, and adding the totals counts each passenger once.
  @Transactional(readOnly = true)
  public List<ShiftVacancyDTO> findOpenSeats(
      DriverModel driver, List<VehicleModel> activeVans, LocalDate today) {
    long capacity =
        activeVans.stream()
            .map(VehicleModel::getCapacity)
            .filter(Objects::nonNull)
            .mapToLong(Integer::longValue)
            .sum();
    if (!driver.isAvailable() || capacity == 0) {
      return List.of();
    }
    Long driverId = driver.getId();
    return sumPassengersPerShift(
            contractItems.countPassengersByShift(driverId, null, today, SEAT_HOLDING),
            unlinkedPassengers.countPassengersByShift(driverId, null, today, SEAT_HOLDING))
        .stream()
        .filter(DriverOccupancyService::isOffered)
        .map(held -> new ShiftVacancyDTO(held.shift(), Math.max(capacity - held.passengers(), 0L)))
        .toList();
  }

  // School runs are offered in the morning and the afternoon; the night only by a driver who
  // already carries someone then.
  static boolean isOffered(ShiftOccupancyDTO held) {
    return held.shift() != OperationShift.NIGHT || held.passengers() > 0;
  }

  List<ShiftOccupancyDTO> sumPassengersPerShift(
      List<ShiftOccupancyDTO> contracted, List<ShiftOccupancyDTO> unlinked) {
    Map<OperationShift, Long> passengers = new EnumMap<>(OperationShift.class);
    Stream.concat(contracted.stream(), unlinked.stream())
        .forEach(
            count ->
                passengers.merge(
                    count.shift(), count.passengers(), (current, added) -> current + added));
    return Arrays.stream(OperationShift.values())
        .map(shift -> new ShiftOccupancyDTO(shift, passengers.getOrDefault(shift, 0L)))
        .toList();
  }
}
