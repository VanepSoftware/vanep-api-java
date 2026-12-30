package br.com.vanep.contract.mapper;

import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contract.dto.ContractItemResponseDTO;
import br.com.vanep.contract.dto.ContractResponseDTO;
import br.com.vanep.contract.dto.ContractTokensDTO;
import br.com.vanep.contract.dto.ContractVehicleResponseDTO;
import br.com.vanep.contract.enums.ContractSituation;
import br.com.vanep.contract.enums.ContractViewer;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contractdocument.mapper.ContractDocumentMapper;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.schedule.mapper.ScheduleMapper;
import br.com.vanep.shared.mapper.InstallmentMapper;
import br.com.vanep.shared.time.PersonAges;
import br.com.vanep.vehicle.mapper.VehiclePhotoUrls;
import br.com.vanep.vehicle.model.VehicleModel;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

@Component
public class ContractMapper {

  private final ScheduleMapper scheduleMapper;
  private final InstallmentMapper installmentMapper;
  private final ContractDocumentMapper documentMapper;

  public ContractMapper(
      ScheduleMapper scheduleMapper,
      InstallmentMapper installmentMapper,
      ContractDocumentMapper documentMapper) {
    this.scheduleMapper = scheduleMapper;
    this.installmentMapper = installmentMapper;
    this.documentMapper = documentMapper;
  }

  public ContractResponseDTO toResponse(
      ContractModel contract,
      Collection<ContractItemModel> contractItems,
      ContractTokensDTO tokens,
      @Nullable VehicleModel vehicle,
      Map<Long, AddressResponseDTO> schoolAddresses,
      LocalDate today,
      @Nullable ContractDocumentModel document,
      ContractViewer viewer) {
    ClientDriverModel link = contract.getClientDriver();
    boolean showVehicle = viewer.seesVehicle(contract.getStatus());
    return new ContractResponseDTO(
        contract.getToken(),
        link.getToken(),
        link.getClient().getToken(),
        link.getClient().getUser().getName(),
        viewer.seesClientPhone(contract.getStatus()) ? link.getClient().getUser().getPhone() : null,
        link.getDriver().getToken(),
        link.getDriver().getUser().getName(),
        link.getDriver().getDisplayName(),
        link.getDriver().getWaitToleranceMinutes(),
        showVehicle ? tokens.vehicleOf(contract.getVehicleId()) : null,
        showVehicle && vehicle != null ? toVehicleResponse(vehicle) : null,
        contract.getStatus(),
        ContractSituation.deriveFrom(contract.getStatus(), document),
        contract.getStartsOn(),
        contract.getEndsOn(),
        contract.getTotalAmount(),
        contract.getInstallments(),
        installmentMapper.amountOf(contract.getTotalAmount(), contract.getInstallments()),
        installmentMapper.lastAmountOf(contract.getTotalAmount(), contract.getInstallments()),
        contract.getDueDay(),
        contractItems.stream()
            .map(item -> toItemResponse(item, tokens, schoolAddresses, today))
            .toList(),
        document == null ? null : documentMapper.toResponse(document, viewer.seesDiagnostics()),
        document == null
            ? null
            : documentMapper.toSignatureResponse(
                document, contract.getStatus(), viewer.seesDiagnostics()),
        contract.getClosedAt(),
        contract.getCreatedAt(),
        lastActivityAt(contract.getUpdatedAt(), document == null ? null : document.getUpdatedAt()));
  }

  ContractVehicleResponseDTO toVehicleResponse(VehicleModel vehicle) {
    return new ContractVehicleResponseDTO(
        vehicle.getPlate(),
        vehicle.getBrand(),
        vehicle.getModel(),
        vehicle.getManufactureYear(),
        vehicle.getColor(),
        VehiclePhotoUrls.frontOf(vehicle),
        VehiclePhotoUrls.sideOf(vehicle));
  }

  static Instant lastActivityAt(Instant contractUpdatedAt, @Nullable Instant documentUpdatedAt) {
    if (documentUpdatedAt == null) {
      return contractUpdatedAt;
    }
    if (contractUpdatedAt == null) {
      return documentUpdatedAt;
    }
    return documentUpdatedAt.isAfter(contractUpdatedAt) ? documentUpdatedAt : contractUpdatedAt;
  }

  public ContractItemResponseDTO toItemResponse(
      ContractItemModel item,
      ContractTokensDTO tokens,
      Map<Long, AddressResponseDTO> schoolAddresses,
      LocalDate today) {
    ContractItemModel.Snapshot snapshot = item.getSnapshot();
    AddressResponseDTO schoolAddress =
        item.getSchoolId() == null ? null : schoolAddresses.get(item.getSchoolId());
    return new ContractItemResponseDTO(
        item.getToken(),
        tokens.dependents().get(item.getDependentId()),
        snapshot.dependent().name(),
        PersonAges.ageOn(snapshot.dependent().birthDate(), today),
        tokens.schools().get(item.getSchoolId()),
        snapshot.school().name(),
        schoolAddress,
        item.getPickupZipCode(),
        item.getPickupStreet(),
        item.getPickupNumber(),
        item.getPickupComplement(),
        item.getPickupNeighborhood(),
        tokens.cities().get(item.getPickupCityId()),
        snapshot.pickup().cityName(),
        snapshot.pickup().stateUf(),
        scheduleMapper.toSlotResponses(item.getSchedule()));
  }
}
