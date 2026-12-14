package br.com.vanep.contract.mapper;

import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contract.dto.ContractItemResponseDTO;
import br.com.vanep.contract.dto.ContractResponseDTO;
import br.com.vanep.contract.dto.ContractTokensDTO;
import br.com.vanep.contract.enums.ContractSituation;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contractdocument.mapper.ContractDocumentMapper;
import br.com.vanep.contractdocument.model.ContractDocumentModel;
import br.com.vanep.schedule.mapper.ScheduleMapper;
import br.com.vanep.shared.mapper.InstallmentMapper;
import java.time.Instant;
import java.util.Collection;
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
      @Nullable ContractDocumentModel document,
      boolean showAdminDetails) {
    ClientDriverModel link = contract.getClientDriver();
    return new ContractResponseDTO(
        contract.getToken(),
        link.getToken(),
        link.getClient().getToken(),
        link.getClient().getUser().getName(),
        link.getDriver().getToken(),
        link.getDriver().getUser().getName(),
        tokens.vehicleOf(contract.getVehicleId()),
        contract.getStatus(),
        ContractSituation.deriveFrom(contract.getStatus(), document),
        contract.getStartsOn(),
        contract.getEndsOn(),
        contract.getTotalAmount(),
        contract.getInstallments(),
        installmentMapper.amountOf(contract.getTotalAmount(), contract.getInstallments()),
        installmentMapper.lastAmountOf(contract.getTotalAmount(), contract.getInstallments()),
        contract.getDueDay(),
        contractItems.stream().map(item -> toItemResponse(item, tokens)).toList(),
        document == null ? null : documentMapper.toResponse(document, showAdminDetails),
        document == null
            ? null
            : documentMapper.toSignatureResponse(document, contract.getStatus(), showAdminDetails),
        contract.getCreatedAt(),
        lastActivityAt(contract.getUpdatedAt(), document == null ? null : document.getUpdatedAt()));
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

  public ContractItemResponseDTO toItemResponse(ContractItemModel item, ContractTokensDTO tokens) {
    ContractItemModel.Snapshot snapshot = item.getSnapshot();
    return new ContractItemResponseDTO(
        item.getToken(),
        tokens.dependents().get(item.getDependentId()),
        snapshot.dependent().name(),
        tokens.schools().get(item.getSchoolId()),
        snapshot.school().name(),
        item.getPickupZipCode(),
        item.getPickupStreet(),
        item.getPickupNumber(),
        item.getPickupComplement(),
        item.getPickupNeighborhood(),
        tokens.cities().get(item.getPickupCityId()),
        snapshot.pickup().cityName(),
        scheduleMapper.toSlotResponses(item.getSchedule()));
  }
}
