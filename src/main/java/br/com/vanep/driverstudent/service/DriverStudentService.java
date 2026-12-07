package br.com.vanep.driverstudent.service;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contract.repository.ContractItemRepository;
import br.com.vanep.contract.repository.ContractRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.driver.service.DriverService;
import br.com.vanep.driverstudent.dto.ContractStudentRowDTO;
import br.com.vanep.driverstudent.dto.DriverStudentResponseDTO;
import br.com.vanep.driverstudent.dto.UnlinkedStudentRowDTO;
import br.com.vanep.driverstudent.enums.FamilyStatus;
import br.com.vanep.routepassenger.enums.PassengerSource;
import br.com.vanep.schedule.dto.ScheduleSlotResponseDTO;
import br.com.vanep.schedule.mapper.ScheduleMapper;
import br.com.vanep.schedule.repository.ScheduleRepository;
import br.com.vanep.shared.error.ApiProblemException;
import br.com.vanep.trip.service.TripService;
import br.com.vanep.unlinkedpassenger.dto.UnlinkedPassengerFamilyDTO;
import br.com.vanep.unlinkedpassenger.dto.UnlinkedPassengerFamilyKeyDTO;
import br.com.vanep.unlinkedpassenger.model.UnlinkedPassengerModel;
import br.com.vanep.unlinkedpassenger.repository.UnlinkedPassengerRepository;
import br.com.vanep.unlinkedpassenger.service.UnlinkedPassengerFamilyService;
import br.com.vanep.unlinkedpassenger.service.UnlinkedPassengerService;
import br.com.vanep.vehicle.repository.VehicleRepository;
import br.com.vanep.vehicle.service.OwnVehicleService;
import java.text.Collator;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DriverStudentService {

  static final Comparator<DriverStudentResponseDTO> BY_NAME =
      Comparator.comparing(
          (DriverStudentResponseDTO student) -> student.name(),
          Collator.getInstance(Locale.of("pt", "BR")));

  private final DriverService drivers;
  private final UnlinkedPassengerService passengerService;
  private final OwnVehicleService ownVehicles;
  private final ContractItemRepository contractItems;
  private final UnlinkedPassengerRepository passengers;
  private final UnlinkedPassengerFamilyService families;
  private final ScheduleRepository schedules;
  private final ScheduleMapper scheduleMapper;
  private final FamilyStatusPolicy statusPolicy;
  private final VehicleRepository vehicles;
  private final ContractRepository contracts;

  public DriverStudentService(
      DriverService drivers,
      UnlinkedPassengerService passengerService,
      OwnVehicleService ownVehicles,
      ContractItemRepository contractItems,
      UnlinkedPassengerRepository passengers,
      UnlinkedPassengerFamilyService families,
      ScheduleRepository schedules,
      ScheduleMapper scheduleMapper,
      FamilyStatusPolicy statusPolicy,
      VehicleRepository vehicles,
      ContractRepository contracts) {
    this.drivers = drivers;
    this.passengerService = passengerService;
    this.ownVehicles = ownVehicles;
    this.contractItems = contractItems;
    this.passengers = passengers;
    this.families = families;
    this.schedules = schedules;
    this.scheduleMapper = scheduleMapper;
    this.statusPolicy = statusPolicy;
    this.vehicles = vehicles;
    this.contracts = contracts;
  }

  @Transactional(readOnly = true)
  public List<DriverStudentResponseDTO> findMyStudents(String callerUid, String vehicleToken) {
    DriverModel driver = drivers.requireCallerDriver(callerUid);
    Long vehicleId = ownVehicles.findOwnVehicleId(driver, vehicleToken);
    LocalDate today = LocalDate.now(TripService.SERVICE_ZONE);
    List<ContractStudentRowDTO> contracted =
        contractItems.findActiveStudentsOfDriver(driver.getId(), vehicleId, today);
    List<UnlinkedStudentRowDTO> unlinked =
        passengers.findStudentsOfDriver(driver.getId(), vehicleId, today);
    Map<Long, List<ScheduleSlotResponseDTO>> slotsBySchedule = findSlots(contracted, unlinked);
    Map<Long, UnlinkedPassengerFamilyDTO> familyByPassenger = findFamilies(unlinked);
    Map<Long, String> vehicleTokens = findVehicleTokens(contracted);
    return Stream.concat(
            contracted.stream().map(row -> toResponse(row, slotsBySchedule, vehicleTokens)),
            unlinked.stream()
                .map(
                    row ->
                        toResponse(
                            row,
                            slotsBySchedule,
                            familyByPassenger.getOrDefault(
                                row.id(), UnlinkedPassengerFamilyDTO.NONE))))
        .sorted(BY_NAME)
        .toList();
  }

  // Sets the van of a student left without one: an unlinked passenger, or the whole contract of
  // an item. A contract's van is part of what was agreed, so it is only filled, never replaced.
  @Transactional
  public void assignVehicle(String callerUid, String token, String vehicleToken) {
    DriverModel driver = drivers.requireCallerDriver(callerUid);
    Optional<ContractModel> contract =
        contracts.findByItemTokenAndDriverIdAndStatusIn(
            token, driver.getId(), ContractStatus.IN_PROGRESS);
    if (contract.isEmpty()) {
      UnlinkedPassengerModel passenger =
          passengers
              .findByTokenAndDriverId(token, driver.getId())
              .orElseThrow(() -> ApiProblemException.notFound("driver_student.not_found"));
      passenger.setVehicleId(ownVehicles.requireOwnActiveVehicle(driver, vehicleToken).getId());
      return;
    }
    Long vehicleId = ownVehicles.requireOwnActiveVehicle(driver, vehicleToken).getId();
    if (contracts.fillVehicle(contract.get().getId(), vehicleId) == 0) {
      throw ApiProblemException.conflict("driver_student.vehicle.already_set");
    }
  }

  Map<Long, List<ScheduleSlotResponseDTO>> findSlots(
      List<ContractStudentRowDTO> contracted, List<UnlinkedStudentRowDTO> unlinked) {
    List<Long> scheduleIds =
        Stream.concat(
                contracted.stream().map(row -> row.scheduleId()),
                unlinked.stream().map(row -> row.scheduleId()))
            .toList();
    if (scheduleIds.isEmpty()) {
      return Map.of();
    }
    return scheduleMapper.groupSlotRowsBySchedule(
        schedules.findSlotRowsByScheduleIdIn(scheduleIds));
  }

  Map<Long, String> findVehicleTokens(List<ContractStudentRowDTO> contracted) {
    List<Long> vehicleIds =
        contracted.stream()
            .map(row -> row.vehicleId())
            .filter(id -> id != null)
            .distinct()
            .toList();
    if (vehicleIds.isEmpty()) {
      return Map.of();
    }
    return vehicles.findTokensByIdIn(vehicleIds).stream()
        .collect(Collectors.toMap(row -> row.getId(), row -> row.getToken()));
  }

  Map<Long, UnlinkedPassengerFamilyDTO> findFamilies(List<UnlinkedStudentRowDTO> unlinked) {
    return families.findFamiliesByKeys(
        unlinked.stream()
            .map(
                row ->
                    new UnlinkedPassengerFamilyKeyDTO(row.id(), row.vehicleId(), row.dependentId()))
            .toList());
  }

  DriverStudentResponseDTO toResponse(
      ContractStudentRowDTO row,
      Map<Long, List<ScheduleSlotResponseDTO>> slotsBySchedule,
      Map<Long, String> vehicleTokens) {
    return new DriverStudentResponseDTO(
        row.itemToken(),
        PassengerSource.CONTRACT_ITEM,
        row.dependentName(),
        row.schoolToken(),
        row.schoolName(),
        null,
        slotsBySchedule.getOrDefault(row.scheduleId(), List.of()),
        row.vehicleId() == null ? null : vehicleTokens.get(row.vehicleId()),
        row.dependentToken(),
        FamilyStatus.WITH_FAMILY,
        null,
        null);
  }

  DriverStudentResponseDTO toResponse(
      UnlinkedStudentRowDTO row,
      Map<Long, List<ScheduleSlotResponseDTO>> slotsBySchedule,
      UnlinkedPassengerFamilyDTO family) {
    return new DriverStudentResponseDTO(
        row.token(),
        PassengerSource.UNLINKED_PASSENGER,
        row.name(),
        row.schoolToken(),
        row.schoolName(),
        row.schoolShift(),
        slotsBySchedule.getOrDefault(row.scheduleId(), List.of()),
        family.vehicleToken(),
        family.dependentToken(),
        statusPolicy.deriveUnlinkedStatus(family),
        family.invitedAt(),
        family.familyMatch());
  }
}
