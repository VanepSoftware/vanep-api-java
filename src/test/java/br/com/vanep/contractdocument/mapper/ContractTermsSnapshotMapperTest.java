package br.com.vanep.contractdocument.mapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import br.com.vanep.address.model.AddressModel;
import br.com.vanep.city.model.CityModel;
import br.com.vanep.contract.dto.ContractGenerationRequestDTO;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contractdocument.dto.ContractPartiesDTO;
import br.com.vanep.contractdocument.model.ContractDocumentModel.TermsSnapshot;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.schedule.model.ScheduleModel;
import br.com.vanep.schedule.model.ScheduleSlotModel;
import br.com.vanep.schooltransportcredential.dto.CredentialDTO;
import br.com.vanep.schooltransportcredential.enums.CredentialRequirement;
import br.com.vanep.shared.enums.AdjustmentPolicy;
import br.com.vanep.shared.enums.CancellationPolicy;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.shared.mapper.InstallmentMapper;
import br.com.vanep.state.model.StateModel;
import br.com.vanep.user.model.UserModel;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class ContractTermsSnapshotMapperTest {

  private static final Instant ACCEPTED_AT = Instant.parse("2027-01-10T15:20:00Z");
  private static final Instant GENERATED_AT = Instant.parse("2027-01-10T15:20:01Z");

  private final ContractTermsSnapshotMapper mapper =
      new ContractTermsSnapshotMapper(new InstallmentMapper());

  @Test
  void buildsEveryBlockFromTheRegistryTheContractAndTheProposal() {
    TermsSnapshot snapshot = mapper.toSnapshot(contract(), parties(), request(), GENERATED_AT);

    assertThat(snapshot.version()).isEqualTo(TermsSnapshot.CURRENT_VERSION);
    assertThat(snapshot.contractToken()).isEqualTo("contract-token");
    assertThat(snapshot.client())
        .isEqualTo(
            new TermsSnapshot.Client(
                "Maria Conceição",
                "52998224725",
                "maria@vanep.com.br",
                "61999990000",
                new TermsSnapshot.Address(
                    "72000000",
                    "Rua das Acácias",
                    "12",
                    null,
                    "Taguatinga Norte",
                    "Brasília",
                    "DF")));
    assertThat(snapshot.driver().cnpj()).isEqualTo("12345678000190");
    assertThat(snapshot.driver().address().street()).isEqualTo("Rua dos Ipês");
    assertThat(snapshot.driver().cnhCategory()).isEqualTo("D");
    assertThat(snapshot.vehicle().plate()).isEqualTo("ABC1D23");
    assertThat(snapshot.credentials())
        .containsExactly(
            new TermsSnapshot.Credential(
                CredentialRequirement.VEHICLE_INSPECTION, "VIST-1", LocalDate.of(2027, 5, 31)));
    assertThat(snapshot.terms().installmentAmount()).isEqualByComparingTo("350.00");
    assertThat(snapshot.terms().enrollmentFee()).isEqualByComparingTo("150.00");
    assertThat(snapshot.terms().cancellationPolicy())
        .isEqualTo(CancellationPolicy.NOTICE_30_DAYS_WITH_FEE);
    assertThat(snapshot.proposal())
        .isEqualTo(new TermsSnapshot.Proposal("proposal-token", 2, ACCEPTED_AT));
    assertThat(snapshot.consent().childDataConsentAt()).isEqualTo(ACCEPTED_AT);
    assertThat(snapshot.generatedAt()).isEqualTo(GENERATED_AT);
  }

  @Test
  void eachItemCarriesItsSnapshotFullPickupAndSlotsInWeekOrder() {
    TermsSnapshot.Item item =
        mapper.toSnapshot(contract(), parties(), request(), GENERATED_AT).items().getFirst();

    assertThat(item.dependentName()).isEqualTo("João Conceição");
    assertThat(item.dependentBirthDate()).isEqualTo(LocalDate.of(2018, 5, 10));
    assertThat(item.schoolName()).isEqualTo("Colégio São José");
    assertThat(item.pickup())
        .isEqualTo(
            new TermsSnapshot.Address(
                "72000000", "QNL 5", "7", "Casa 2", "Taguatinga Norte", "Brasília", "DF"));
    assertThat(item.slots())
        .extracting(slot -> slot.weekday(), slot -> slot.leg())
        .containsExactly(
            tuple(DayOfWeek.MONDAY, RouteLeg.OUTBOUND),
            tuple(DayOfWeek.MONDAY, RouteLeg.RETURN),
            tuple(DayOfWeek.TUESDAY, RouteLeg.OUTBOUND));
  }

  private ContractModel contract() {
    ContractItemModel item = new ContractItemModel();
    item.setSnapshot(
        new ContractItemModel.Snapshot(
            ContractItemModel.Snapshot.CURRENT_VERSION,
            new ContractItemModel.Snapshot.Dependent("João Conceição", LocalDate.of(2018, 5, 10)),
            new ContractItemModel.Snapshot.School("Colégio São José"),
            new ContractItemModel.Snapshot.Pickup("Brasília", "DF")));
    item.setPickupZipCode("72000000");
    item.setPickupStreet("QNL 5");
    item.setPickupNumber("7");
    item.setPickupComplement("Casa 2");
    item.setPickupNeighborhood("Taguatinga Norte");
    ScheduleModel schedule = new ScheduleModel();
    schedule.addSlot(slot(DayOfWeek.TUESDAY, RouteLeg.OUTBOUND));
    schedule.addSlot(slot(DayOfWeek.MONDAY, RouteLeg.RETURN));
    schedule.addSlot(slot(DayOfWeek.MONDAY, RouteLeg.OUTBOUND));
    item.setSchedule(schedule);
    ContractModel contract = new ContractModel();
    contract.setToken("contract-token");
    contract.setStartsOn(LocalDate.of(2027, 2, 1));
    contract.setEndsOn(LocalDate.of(2027, 12, 15));
    contract.setTotalAmount(new BigDecimal("4200.00"));
    contract.setInstallments(12);
    contract.setDueDay(5);
    contract.addItem(item);
    return contract;
  }

  private ScheduleSlotModel slot(DayOfWeek weekday, RouteLeg leg) {
    ScheduleSlotModel slot = new ScheduleSlotModel();
    slot.setWeekday(weekday);
    slot.setLeg(leg);
    slot.setShift(leg == RouteLeg.OUTBOUND ? OperationShift.MORNING : OperationShift.AFTERNOON);
    slot.setPickupTime(LocalTime.of(6, 40));
    return slot;
  }

  private ContractPartiesDTO parties() {
    UserModel client = new UserModel();
    client.setName("Maria Conceição");
    client.setDocument("52998224725");
    client.setEmail("maria@vanep.com.br");
    client.setPhone("61999990000");
    StateModel df = new StateModel();
    df.setUf("DF");
    CityModel brasilia = new CityModel();
    brasilia.setName("Brasília");
    brasilia.setState(df);
    AddressModel address = new AddressModel();
    address.setCity(brasilia);
    address.setZipCode("72000000");
    address.setStreet("Rua das Acácias");
    address.setNumber("12");
    address.setNeighborhood("Taguatinga Norte");
    UserModel driverUser = new UserModel();
    driverUser.setName("Carlos Ribeiro");
    driverUser.setDocument("11144477735");
    DriverModel driver = new DriverModel();
    driver.setUser(driverUser);
    driver.setDisplayName(driver.getUser().getName());
    driver.setCnpj("12345678000190");
    AddressModel driverAddress = new AddressModel();
    driverAddress.setCity(brasilia);
    driverAddress.setZipCode("72000001");
    driverAddress.setStreet("Rua dos Ipês");
    driverAddress.setNumber("300");
    return new ContractPartiesDTO(client, address, driver, driverAddress, "D");
  }

  private ContractGenerationRequestDTO request() {
    return new ContractGenerationRequestDTO(
        "link",
        LocalDate.of(2027, 2, 1),
        LocalDate.of(2027, 12, 15),
        new BigDecimal("4200.00"),
        12,
        5,
        new BigDecimal("150.00"),
        AdjustmentPolicy.IPCA_AT_RENEWAL,
        CancellationPolicy.NOTICE_30_DAYS_WITH_FEE,
        60L,
        new ContractGenerationRequestDTO.Vehicle(
            "ABC1D23", "Mercedes-Benz", "Sprinter", 2022, "Branca", 15),
        List.of(),
        List.of(
            new CredentialDTO(
                CredentialRequirement.VEHICLE_INSPECTION, "VIST-1", LocalDate.of(2027, 5, 31))),
        new ContractGenerationRequestDTO.Proposal("proposal-token", 2, ACCEPTED_AT),
        ACCEPTED_AT,
        false);
  }
}
