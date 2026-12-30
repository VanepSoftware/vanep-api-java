package br.com.vanep.driveroccupancy.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.repository.ContractItemRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.driver.service.DriverService;
import br.com.vanep.driveroccupancy.dto.DriverOccupancyResponseDTO;
import br.com.vanep.driveroccupancy.dto.ShiftOccupancyDTO;
import br.com.vanep.driveroccupancy.dto.ShiftVacancyDTO;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.unlinkedpassenger.repository.UnlinkedPassengerRepository;
import br.com.vanep.vehicle.model.VehicleModel;
import br.com.vanep.vehicle.service.OwnVehicleService;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DriverOccupancyServiceTest {
  private static final LocalDate TODAY = LocalDate.of(2027, 3, 1);
  private static final List<ContractStatus> RIDING = List.of(ContractStatus.ACTIVE);
  private static final List<ContractStatus> SEAT_HOLDING =
      List.of(
          ContractStatus.AWAITING_SIGNATURES,
          ContractStatus.SIGNED,
          ContractStatus.ACTIVE,
          ContractStatus.SUSPENDED);

  @Mock private DriverService drivers;
  @Mock private ContractItemRepository contractItems;
  @Mock private UnlinkedPassengerRepository unlinkedPassengers;
  @Mock private OwnVehicleService ownVehicles;

  private DriverOccupancyService service;
  private DriverModel driver;

  @BeforeEach
  void setUp() {
    service = new DriverOccupancyService(drivers, contractItems, unlinkedPassengers, ownVehicles);
    driver = new DriverModel();
    driver.setId(7L);
  }

  @Test
  void addsContractedAndUnlinkedPassengersPerShiftInEnumOrder() {
    when(contractItems.countPassengersByShift(7L, null, TODAY, RIDING))
        .thenReturn(
            List.of(
                new ShiftOccupancyDTO(OperationShift.AFTERNOON, 9L),
                new ShiftOccupancyDTO(OperationShift.MORNING, 14L)));
    when(unlinkedPassengers.countPassengersByShift(7L, null, TODAY, RIDING))
        .thenReturn(
            List.of(
                new ShiftOccupancyDTO(OperationShift.MORNING, 2L),
                new ShiftOccupancyDTO(OperationShift.AFTERNOON, 3L)));
    when(contractItems.countDependents(7L, null, TODAY, RIDING)).thenReturn(24L);
    when(unlinkedPassengers.countStudents(7L, null, TODAY, RIDING)).thenReturn(4L);

    DriverOccupancyResponseDTO occupancy = service.findOccupancy(driver, null, TODAY);

    assertThat(occupancy.shifts())
        .extracting(count -> count.shift(), count -> count.passengers())
        .containsExactly(
            tuple(OperationShift.MORNING, 16L),
            tuple(OperationShift.AFTERNOON, 12L),
            tuple(OperationShift.NIGHT, 0L));
    assertThat(occupancy.students()).isEqualTo(28L);
    assertThat(occupancy.studentsWithFamily()).isEqualTo(24L);
  }

  @Test
  void answersEveryShiftWithZeroWhenTheDriverHasNoPassengers() {
    when(contractItems.countPassengersByShift(7L, null, TODAY, RIDING)).thenReturn(List.of());
    when(unlinkedPassengers.countPassengersByShift(7L, null, TODAY, RIDING)).thenReturn(List.of());

    DriverOccupancyResponseDTO occupancy = service.findOccupancy(driver, null, TODAY);

    assertThat(occupancy.shifts())
        .extracting(count -> count.shift(), count -> count.passengers())
        .containsExactly(
            tuple(OperationShift.MORNING, 0L),
            tuple(OperationShift.AFTERNOON, 0L),
            tuple(OperationShift.NIGHT, 0L));
    assertThat(occupancy.students()).isZero();
    assertThat(occupancy.studentsWithFamily()).isZero();
  }

  @Test
  void resolvesTheCallersDriverForTheirOwnOccupancy() {
    when(drivers.requireCallerDriver("driver-uid")).thenReturn(driver);

    DriverOccupancyResponseDTO occupancy = service.findMyOccupancy("driver-uid", null, null);

    assertThat(occupancy.shifts()).hasSize(OperationShift.values().length);
  }

  @Test
  void onAChosenDayCountsTheSeatsHeldOnThatDay() {
    LocalDate startsOn = LocalDate.of(2027, 2, 1);
    when(drivers.requireCallerDriver("driver-uid")).thenReturn(driver);
    when(ownVehicles.findOwnVehicleId(driver, null)).thenReturn(null);
    when(contractItems.countPassengersByShift(7L, null, startsOn, SEAT_HOLDING))
        .thenReturn(List.of(new ShiftOccupancyDTO(OperationShift.MORNING, 5L)));
    when(unlinkedPassengers.countPassengersByShift(7L, null, startsOn, SEAT_HOLDING))
        .thenReturn(List.of(new ShiftOccupancyDTO(OperationShift.MORNING, 1L)));
    when(contractItems.countDependents(7L, null, startsOn, SEAT_HOLDING)).thenReturn(5L);
    when(unlinkedPassengers.countStudents(7L, null, startsOn, SEAT_HOLDING)).thenReturn(1L);

    DriverOccupancyResponseDTO occupancy = service.findMyOccupancy("driver-uid", null, startsOn);

    assertThat(occupancy.students()).isEqualTo(6L);
    assertThat(occupancy.studentsWithFamily()).isEqualTo(5L);

    assertThat(occupancy.shifts())
        .extracting(count -> count.shift(), count -> count.passengers())
        .contains(tuple(OperationShift.MORNING, 6L));
  }

  @Test
  void aMergedUnlinkedPassengerCountsAsAStudentWithFamily() {
    when(contractItems.countDependents(7L, null, TODAY, RIDING)).thenReturn(24L);
    when(unlinkedPassengers.countStudents(7L, null, TODAY, RIDING)).thenReturn(4L);
    when(unlinkedPassengers.countMergedStudents(7L, null, TODAY, RIDING)).thenReturn(1L);

    DriverOccupancyResponseDTO occupancy = service.findOccupancy(driver, null, TODAY);

    assertThat(occupancy.students()).isEqualTo(28L);
    assertThat(occupancy.studentsWithFamily()).isEqualTo(25L);
  }

  @Test
  void filtersTheUnlinkedPassengersByTheChosenVan() {
    when(drivers.requireCallerDriver("driver-uid")).thenReturn(driver);
    when(ownVehicles.findOwnVehicleId(driver, "van-a")).thenReturn(30L);
    when(unlinkedPassengers.countStudents(eq(7L), eq(30L), any(), eq(RIDING))).thenReturn(2L);

    DriverOccupancyResponseDTO occupancy = service.findMyOccupancy("driver-uid", "van-a", null);

    assertThat(occupancy.students()).isEqualTo(2L);
  }

  @Test
  void openSeatsAddTheCapacityOfEveryVanMinusTheSeatsAlreadyHeld() {
    driver.setAvailable(true);
    when(contractItems.countPassengersByShift(7L, null, TODAY, SEAT_HOLDING))
        .thenReturn(
            List.of(
                new ShiftOccupancyDTO(OperationShift.MORNING, 12L),
                new ShiftOccupancyDTO(OperationShift.AFTERNOON, 19L)));
    when(unlinkedPassengers.countPassengersByShift(7L, null, TODAY, SEAT_HOLDING))
        .thenReturn(List.of(new ShiftOccupancyDTO(OperationShift.MORNING, 2L)));

    List<ShiftVacancyDTO> vacancies =
        service.findOpenSeats(driver, List.of(van(15), van(5)), TODAY);

    assertThat(vacancies)
        .containsExactly(
            new ShiftVacancyDTO(OperationShift.MORNING, 6L),
            new ShiftVacancyDTO(OperationShift.AFTERNOON, 1L));
  }

  @Test
  void aShiftWithMoreSeatsHeldThanTheVansCarryHasNoOpenSeat() {
    driver.setAvailable(true);
    when(contractItems.countPassengersByShift(7L, null, TODAY, SEAT_HOLDING))
        .thenReturn(List.of(new ShiftOccupancyDTO(OperationShift.MORNING, 17L)));
    when(unlinkedPassengers.countPassengersByShift(7L, null, TODAY, SEAT_HOLDING))
        .thenReturn(List.of());

    assertThat(service.findOpenSeats(driver, List.of(van(15)), TODAY))
        .containsExactly(
            new ShiftVacancyDTO(OperationShift.MORNING, 0L),
            new ShiftVacancyDTO(OperationShift.AFTERNOON, 15L));
  }

  @Test
  void theNightShowsOnlyForADriverWhoAlreadyCarriesSomeoneAtNight() {
    driver.setAvailable(true);
    when(contractItems.countPassengersByShift(7L, null, TODAY, SEAT_HOLDING))
        .thenReturn(List.of(new ShiftOccupancyDTO(OperationShift.NIGHT, 3L)));
    when(unlinkedPassengers.countPassengersByShift(7L, null, TODAY, SEAT_HOLDING))
        .thenReturn(List.of());

    assertThat(service.findOpenSeats(driver, List.of(van(15)), TODAY))
        .extracting(ShiftVacancyDTO::shift, ShiftVacancyDTO::spots)
        .containsExactly(
            tuple(OperationShift.MORNING, 15L),
            tuple(OperationShift.AFTERNOON, 15L),
            tuple(OperationShift.NIGHT, 12L));
  }

  @Test
  void noOpenSeatIsShownForADriverNotTakingStudentsOrWithoutACapacityToCount() {
    driver.setAvailable(false);
    assertThat(service.findOpenSeats(driver, List.of(van(15)), TODAY)).isEmpty();

    driver.setAvailable(true);
    assertThat(service.findOpenSeats(driver, List.of(), TODAY)).isEmpty();
    assertThat(service.findOpenSeats(driver, List.of(van(null)), TODAY)).isEmpty();
  }

  private static VehicleModel van(Integer capacity) {
    VehicleModel van = new VehicleModel();
    van.setCapacity(capacity);
    return van;
  }
}
