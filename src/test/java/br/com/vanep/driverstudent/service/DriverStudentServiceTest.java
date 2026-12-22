package br.com.vanep.driverstudent.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import br.com.vanep.contract.repository.ContractItemRepository;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.driver.service.DriverService;
import br.com.vanep.driverstudent.dto.ContractStudentRowDTO;
import br.com.vanep.driverstudent.dto.DriverStudentResponseDTO;
import br.com.vanep.driverstudent.dto.UnlinkedStudentRowDTO;
import br.com.vanep.schedule.mapper.ScheduleMapper;
import br.com.vanep.schedule.repository.ScheduleRepository;
import br.com.vanep.shared.enums.SchoolShift;
import br.com.vanep.unlinkedpassenger.repository.UnlinkedPassengerRepository;
import br.com.vanep.unlinkedpassenger.service.UnlinkedPassengerFamilyService;
import br.com.vanep.vehicle.repository.VehicleRepository;
import br.com.vanep.vehicle.service.OwnVehicleService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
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
  @Mock private OwnVehicleService ownVehicles;
  @Mock private ContractItemRepository contractItems;
  @Mock private UnlinkedPassengerRepository passengers;
  @Mock private UnlinkedPassengerFamilyService families;
  @Mock private ScheduleRepository schedules;
  @Mock private VehicleRepository vehicles;

  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-12-20T15:00:00Z"), ZoneOffset.UTC);
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 20);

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
            ownVehicles,
            contractItems,
            passengers,
            families,
            schedules,
            new ScheduleMapper(),
            new FamilyStatusPolicy(),
            vehicles,
            FIXED_CLOCK);
  }

  @Test
  void aContractStudentAnswersTheVanAndStartsOnOfItsContractAndUnlinkedHasNullStartsOn() {
    LocalDate startsOn = LocalDate.of(2027, 2, 1);
    when(contractItems.findStudentsOfDriver(any(), any(), any()))
        .thenReturn(
            List.of(
                new ContractStudentRowDTO(
                    "item-1",
                    "contract-1",
                    "Lucas",
                    "lucas",
                    "school",
                    "Escola",
                    1L,
                    501L,
                    startsOn),
                new ContractStudentRowDTO(
                    "item-2", "contract-2", "Bia", "bia", "school", "Escola", 2L, null, startsOn)));
    when(passengers.findStudentsOfDriver(any(), any(), any()))
        .thenReturn(
            List.of(
                new UnlinkedStudentRowDTO(
                    9L,
                    "unlinked-1",
                    "Ana",
                    "school",
                    "Escola",
                    SchoolShift.MORNING,
                    null,
                    null,
                    3L)));
    when(vehicles.findTokensByIdIn(List.of(501L)))
        .thenReturn(List.of(new VehicleToken(501L, "van-a")));

    List<DriverStudentResponseDTO> students = service.findMyStudents("driver-uid", "van-a");

    assertThat(students)
        .extracting(
            student -> student.name(),
            student -> student.vehicleToken(),
            student -> student.startsOn(),
            student -> student.contractToken())
        .containsExactly(
            tuple("Ana", null, null, null),
            tuple("Bia", null, startsOn, "contract-2"),
            tuple("Lucas", "van-a", startsOn, "contract-1"));
    verify(contractItems).findStudentsOfDriver(eq(7L), eq(501L), eq(TODAY));
    verify(passengers).findStudentsOfDriver(eq(7L), eq(501L), eq(TODAY));
  }

  @Test
  void ordersSameNameStudentsDeterministicallyByStartsOnThenToken() {
    LocalDate currentTerm = LocalDate.of(2026, 2, 1);
    LocalDate renewalTerm = LocalDate.of(2027, 2, 1);
    when(contractItems.findStudentsOfDriver(any(), any(), any()))
        .thenReturn(
            List.of(
                new ContractStudentRowDTO(
                    "item-b",
                    "contract-b",
                    "Lucas",
                    "lucas",
                    "school",
                    "Escola",
                    1L,
                    null,
                    renewalTerm),
                new ContractStudentRowDTO(
                    "item-a",
                    "contract-a",
                    "Lucas",
                    "lucas",
                    "school",
                    "Escola",
                    2L,
                    null,
                    renewalTerm),
                new ContractStudentRowDTO(
                    "item-current",
                    "contract-current",
                    "Lucas",
                    "lucas",
                    "school",
                    "Escola",
                    3L,
                    null,
                    currentTerm)));

    List<DriverStudentResponseDTO> students = service.findMyStudents("driver-uid", null);

    assertThat(students)
        .extracting(student -> student.token(), student -> student.startsOn())
        .containsExactly(
            tuple("item-current", currentTerm),
            tuple("item-a", renewalTerm),
            tuple("item-b", renewalTerm));
  }

  @Test
  void contractsWithoutAVanLookNoVanUp() {
    LocalDate startsOn = LocalDate.of(2027, 2, 1);
    when(contractItems.findStudentsOfDriver(any(), any(), any()))
        .thenReturn(
            List.of(
                new ContractStudentRowDTO(
                    "item-2", "contract-2", "Bia", "bia", "school", "Escola", 2L, null, startsOn)));

    List<DriverStudentResponseDTO> students = service.findMyStudents("driver-uid", null);

    assertThat(students)
        .extracting(
            student -> student.token(),
            student -> student.vehicleToken(),
            student -> student.startsOn())
        .containsExactly(tuple("item-2", null, startsOn));
    verify(vehicles, never()).findTokensByIdIn(any());
  }

  private record VehicleToken(Long getId, String getToken)
      implements VehicleRepository.IdAndToken {}
}
