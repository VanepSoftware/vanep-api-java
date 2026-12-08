package br.com.vanep.driverstudent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import br.com.vanep.contract.repository.ContractItemRepository;
import br.com.vanep.dependentguardian.service.DependentGuardianService;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.driver.service.DriverService;
import br.com.vanep.driverstudent.dto.ContractStudentRowDTO;
import br.com.vanep.driverstudent.dto.DriverStudentResponseDTO;
import br.com.vanep.schedule.mapper.ScheduleMapper;
import br.com.vanep.schedule.repository.ScheduleRepository;
import br.com.vanep.unlinkedpassenger.repository.UnlinkedPassengerRepository;
import br.com.vanep.unlinkedpassenger.service.UnlinkedPassengerFamilyService;
import br.com.vanep.unlinkedpassenger.service.UnlinkedPassengerService;
import br.com.vanep.vehicle.repository.VehicleRepository;
import br.com.vanep.vehicle.service.OwnVehicleService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DriverStudentServiceTest {

  @Mock private DriverService drivers;
  @Mock private UnlinkedPassengerService passengerService;
  @Mock private OwnVehicleService ownVehicles;
  @Mock private ContractItemRepository contractItems;
  @Mock private UnlinkedPassengerRepository passengers;
  @Mock private UnlinkedPassengerFamilyService families;
  @Mock private ScheduleRepository schedules;
  @Mock private VehicleRepository vehicles;
  @Mock private DependentGuardianService guardians;

  private DriverStudentService service;
  private DriverModel driver;

  @BeforeEach
  void setUp() {
    driver = new DriverModel();
    driver.setId(7L);
    when(drivers.requireCallerDriver("driver-uid")).thenReturn(driver);
    when(ownVehicles.findOwnVehicleId(driver, "van-a")).thenReturn(501L);
    when(passengers.findStudentsOfDriver(any(), any(), any())).thenReturn(List.of());
    when(families.findFamiliesByKeys(any())).thenReturn(Map.of());
    when(schedules.findSlotRowsByScheduleIdIn(any())).thenReturn(List.of());
    service =
        new DriverStudentService(
            drivers,
            passengerService,
            ownVehicles,
            contractItems,
            passengers,
            families,
            schedules,
            new ScheduleMapper(),
            new FamilyStatusPolicy(),
            vehicles,
            guardians);
  }

  @Test
  void aContractStudentAnswersTheVanOfItsContract() {
    when(contractItems.findActiveStudentsOfDriver(any(), any(), any()))
        .thenReturn(
            List.of(
                new ContractStudentRowDTO("item-1", "Lucas", "lucas", "school", "Escola", 1L, 501L),
                new ContractStudentRowDTO("item-2", "Bia", "bia", "school", "Escola", 2L, null)));
    when(vehicles.findTokensByIdIn(List.of(501L)))
        .thenReturn(List.of(new VehicleToken(501L, "van-a")));

    List<DriverStudentResponseDTO> students = service.findMyStudents("driver-uid", "van-a");

    assertThat(students)
        .extracting(student -> student.name(), student -> student.vehicleToken())
        .containsExactly(tuple("Bia", null), tuple("Lucas", "van-a"));
    verify(contractItems).findActiveStudentsOfDriver(eq(7L), eq(501L), any());
  }

  @Test
  void contractsWithoutAVanLookNoVanUp() {
    when(contractItems.findActiveStudentsOfDriver(any(), any(), any()))
        .thenReturn(
            List.of(
                new ContractStudentRowDTO("item-2", "Bia", "bia", "school", "Escola", 2L, null)));

    service.findMyStudents("driver-uid", null);

    verify(vehicles, never()).findTokensByIdIn(any());
  }

  private record VehicleToken(Long getId, String getToken)
      implements VehicleRepository.IdAndToken {}
}
