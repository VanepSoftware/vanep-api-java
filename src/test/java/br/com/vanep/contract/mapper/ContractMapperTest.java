package br.com.vanep.contract.mapper;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.client.model.ClientModel;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contract.dto.ContractItemResponseDTO;
import br.com.vanep.contract.dto.ContractResponseDTO;
import br.com.vanep.contract.dto.ContractTokensDTO;
import br.com.vanep.contract.dto.ContractVehicleResponseDTO;
import br.com.vanep.contract.enums.ContractSituation;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.enums.ContractViewer;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contractdocument.enums.ContractDocumentFailureCode;
import br.com.vanep.contractdocument.enums.ContractDocumentStatus;
import br.com.vanep.contractdocument.mapper.ContractDocumentMapper;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.contractdocument.model.TermsSnapshotFixtures;
import br.com.vanep.contractdocument.service.SignatureDeadlinePolicy;
import br.com.vanep.contracttemplate.enums.ContractTemplateType;
import br.com.vanep.contracttemplate.model.ContractTemplateModel;
import br.com.vanep.driver.model.DriverModel;
import br.com.vanep.media.model.MediaFileModel;
import br.com.vanep.schedule.mapper.ScheduleMapper;
import br.com.vanep.schedule.model.ScheduleModel;
import br.com.vanep.shared.mapper.InstallmentMapper;
import br.com.vanep.user.model.UserModel;
import br.com.vanep.vehicle.model.VehicleModel;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ContractMapperTest {

  private static final LocalDate TODAY = LocalDate.of(2027, 1, 10);
  private static final Instant CREATED_AT = Instant.parse("2027-01-10T10:00:00Z");
  private static final Instant CONTRACT_UPDATED_AT = Instant.parse("2027-01-10T12:00:00Z");
  private static final Instant DOC_NEWER = Instant.parse("2027-01-11T15:00:00Z");
  private static final Instant DOC_OLDER = Instant.parse("2027-01-10T11:00:00Z");

  private final ContractMapper mapper =
      new ContractMapper(
          new ScheduleMapper(),
          new InstallmentMapper(),
          new ContractDocumentMapper(new SignatureDeadlinePolicy(Duration.ofHours(48))));

  @Test
  void computesUpdatedAtAsMaxOfContractAndDocumentAndDerivesSituationFromModel() {
    ContractModel contract = contract(ContractStatus.AWAITING_SIGNATURES, CONTRACT_UPDATED_AT);
    ContractDocumentModel document = document(ContractDocumentStatus.FAILED, DOC_NEWER);
    document.setFailedAt(DOC_NEWER);
    document.setFailureCode(ContractDocumentFailureCode.RENDER_FAILED);

    ContractResponseDTO withoutAdminDetails =
        mapper.toResponse(
            contract,
            List.of(),
            emptyTokens(),
            null,
            Map.of(),
            TODAY,
            document,
            ContractViewer.CLIENT);
    assertThat(withoutAdminDetails.situation()).isEqualTo(ContractSituation.DOCUMENT_FAILED);
    assertThat(withoutAdminDetails.updatedAt()).isEqualTo(DOC_NEWER);
    assertThat(withoutAdminDetails.document().failedAt()).isNull();
    assertThat(withoutAdminDetails.document().failureCode()).isNull();

    ContractResponseDTO withAdminDetails =
        mapper.toResponse(
            contract,
            List.of(),
            emptyTokens(),
            null,
            Map.of(),
            TODAY,
            document,
            ContractViewer.ADMIN_WITH_DIAGNOSTICS);
    assertThat(withAdminDetails.situation()).isEqualTo(ContractSituation.DOCUMENT_FAILED);
    assertThat(withAdminDetails.updatedAt()).isEqualTo(DOC_NEWER);
    assertThat(withAdminDetails.document().failedAt()).isEqualTo(DOC_NEWER);
    assertThat(withAdminDetails.document().failureCode())
        .isEqualTo(ContractDocumentFailureCode.RENDER_FAILED);
  }

  @Test
  void keepsContractUpdatedAtWhenContractIsNewerOrDocumentIsAbsent() {
    ContractModel contract = contract(ContractStatus.AWAITING_SIGNATURES, CONTRACT_UPDATED_AT);
    ContractDocumentModel olderDoc = document(ContractDocumentStatus.READY, DOC_OLDER);

    ContractResponseDTO withOlderDoc =
        mapper.toResponse(
            contract,
            List.of(),
            emptyTokens(),
            null,
            Map.of(),
            TODAY,
            olderDoc,
            ContractViewer.CLIENT);
    assertThat(withOlderDoc.updatedAt()).isEqualTo(CONTRACT_UPDATED_AT);
    assertThat(withOlderDoc.situation()).isEqualTo(ContractSituation.AWAITING_SEND);

    ContractResponseDTO withoutDoc =
        mapper.toResponse(
            contract,
            List.of(),
            emptyTokens(),
            null,
            Map.of(),
            TODAY,
            null,
            ContractViewer.ADMIN_WITH_DIAGNOSTICS);
    assertThat(withoutDoc.updatedAt()).isEqualTo(CONTRACT_UPDATED_AT);
    assertThat(withoutDoc.driverName()).isEqualTo("Carlos Ribeiro");
    assertThat(withoutDoc.driverDisplayName()).isEqualTo("Trans Vans");
    assertThat(withoutDoc.situation()).isEqualTo(ContractSituation.AWAITING_SIGNATURES);
    assertThat(withoutDoc.document()).isNull();
    assertThat(withoutDoc.signature()).isNull();
  }

  @Test
  void mapsSchoolAddressDependentAgePickupStateUfAndDriverWaitTolerance() {
    ContractModel contract = contract(ContractStatus.ACTIVE, CONTRACT_UPDATED_AT);
    contract.getClientDriver().getDriver().setWaitToleranceMinutes(10);
    AddressResponseDTO schoolAddress = schoolAddress();
    ContractItemModel withBirthDate = item(7L, LocalDate.of(2018, 1, 10));
    ContractItemModel withoutBirthDate = item(8L, null);

    ContractResponseDTO response =
        mapper.toResponse(
            contract,
            List.of(withBirthDate, withoutBirthDate),
            emptyTokens(),
            null,
            Map.of(7L, schoolAddress),
            TODAY,
            null,
            ContractViewer.CLIENT);

    assertThat(response.driverWaitToleranceMinutes()).isEqualTo(10);
    assertThat(response.items()).hasSize(2);
    ContractItemResponseDTO first = response.items().get(0);
    assertThat(first.dependentAge()).isEqualTo(9);
    assertThat(first.schoolAddress()).isEqualTo(schoolAddress);
    assertThat(first.pickupStateUf()).isEqualTo("SP");

    ContractItemResponseDTO second = response.items().get(1);
    assertThat(second.dependentAge()).isNull();
    assertThat(second.schoolAddress()).isNull();
    assertThat(second.pickupStateUf()).isEqualTo("SP");
  }

  @Test
  void keepsDriverWaitToleranceNullWhenDriverHasNotConfiguredOne() {
    ContractModel contract = contract(ContractStatus.ACTIVE, CONTRACT_UPDATED_AT);

    ContractResponseDTO response =
        mapper.toResponse(
            contract, List.of(), emptyTokens(), null, Map.of(), TODAY, null, ContractViewer.CLIENT);

    assertThat(response.driverWaitToleranceMinutes()).isNull();
  }

  @Test
  void carriesTheVanWithPlateAndPhotosAndTheMomentTheContractClosed() {
    ContractModel contract = contract(ContractStatus.TERMINATED, CONTRACT_UPDATED_AT);
    contract.setClosedAt(DOC_NEWER);
    MediaFileModel front = new MediaFileModel();
    front.setToken("front-media");
    VehicleModel vehicle = new VehicleModel();
    vehicle.setToken("van");
    vehicle.setPlate("SDF4E21");
    vehicle.setBrand("Mercedes-Benz");
    vehicle.setModel("Sprinter 415");
    vehicle.setManufactureYear(2022);
    vehicle.setColor("Branca");
    vehicle.setPhotoFront(front);

    ContractResponseDTO response =
        mapper.toResponse(
            contract,
            List.of(),
            emptyTokens(),
            vehicle,
            Map.of(),
            TODAY,
            null,
            ContractViewer.CLIENT);

    assertThat(response.closedAt()).isEqualTo(DOC_NEWER);
    assertThat(response.vehicle())
        .isEqualTo(
            new ContractVehicleResponseDTO(
                "SDF4E21",
                "Mercedes-Benz",
                "Sprinter 415",
                2022,
                "Branca",
                "/api/vehicles/van/photo-front?v=front-media",
                null));
  }

  @Test
  void aContractInProgressWithoutVanHasNeitherVehicleNorClosingMoment() {
    ContractResponseDTO response =
        mapper.toResponse(
            contract(ContractStatus.ACTIVE, CONTRACT_UPDATED_AT),
            List.of(),
            emptyTokens(),
            null,
            Map.of(),
            TODAY,
            null,
            ContractViewer.CLIENT);

    assertThat(response.vehicle()).isNull();
    assertThat(response.closedAt()).isNull();
  }

  private static ContractItemModel item(Long schoolId, LocalDate birthDate) {
    ContractItemModel item = new ContractItemModel();
    item.setToken("item-" + schoolId);
    item.setDependentId(11L);
    item.setSchoolId(schoolId);
    item.setPickupCityId(9L);
    item.setPickupStreet("Rua A");
    item.setSnapshot(
        new ContractItemModel.Snapshot(
            ContractItemModel.Snapshot.CURRENT_VERSION,
            new ContractItemModel.Snapshot.Dependent("Lucas", birthDate),
            new ContractItemModel.Snapshot.School("Escola Municipal"),
            new ContractItemModel.Snapshot.Pickup("Campinas", "SP")));
    item.setSchedule(new ScheduleModel());
    return item;
  }

  private static AddressResponseDTO schoolAddress() {
    return new AddressResponseDTO(
        "school-addr",
        "13073000",
        "Avenida Brasil",
        "500",
        null,
        "Guanabara",
        "city-campinas",
        "Campinas",
        "SP",
        null,
        null,
        true,
        CREATED_AT);
  }

  private static ContractTokensDTO emptyTokens() {
    return new ContractTokensDTO(Map.of(), Map.of(), Map.of(), Map.of());
  }

  private static ContractModel contract(ContractStatus status, Instant updatedAt) {
    UserModel clientUser = new UserModel();
    clientUser.setName("Maria Silva");
    ClientModel client = new ClientModel();
    client.setToken("client-token");
    client.setUser(clientUser);

    UserModel driverUser = new UserModel();
    driverUser.setName("Carlos Ribeiro");
    DriverModel driver = new DriverModel();
    driver.setToken("driver-token");
    driver.setUser(driverUser);
    driver.setDisplayName("Trans Vans");

    ClientDriverModel link = new ClientDriverModel();
    link.setToken("link-token");
    link.setClient(client);
    link.setDriver(driver);

    ContractModel contract = new ContractModel();
    contract.setToken("contract-token");
    contract.setClientDriver(link);
    contract.setStatus(status);
    contract.setStartsOn(LocalDate.of(2027, 2, 1));
    contract.setEndsOn(LocalDate.of(2027, 12, 31));
    contract.setTotalAmount(new BigDecimal("1200.00"));
    contract.setInstallments(12);
    contract.setDueDay(10);
    contract.setCreatedAt(CREATED_AT);
    contract.setUpdatedAt(updatedAt);
    return contract;
  }

  private static ContractDocumentModel document(ContractDocumentStatus status, Instant updatedAt) {
    ContractTemplateModel template = new ContractTemplateModel();
    template.setContractType(ContractTemplateType.CONTRACT);
    template.setVersion(1);

    ContractDocumentModel document = new ContractDocumentModel();
    document.setStatus(status);
    document.setTemplate(template);
    document.setTermsSnapshot(TermsSnapshotFixtures.oneDependent());
    document.setUpdatedAt(updatedAt);
    return document;
  }
}
