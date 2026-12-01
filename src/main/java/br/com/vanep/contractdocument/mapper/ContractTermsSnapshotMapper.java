package br.com.vanep.contractdocument.mapper;

import br.com.vanep.address.model.AddressModel;
import br.com.vanep.contract.dto.ContractGenerationRequestDTO;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.contractdocument.dto.ContractPartiesDTO;
import br.com.vanep.contractdocument.model.ContractDocumentModel.TermsSnapshot;
import br.com.vanep.schedule.model.ScheduleSlotModel;
import br.com.vanep.shared.mapper.InstallmentMapper;
import java.time.Instant;
import java.util.Comparator;
import org.springframework.stereotype.Component;

@Component
public class ContractTermsSnapshotMapper {

  private static final Comparator<ScheduleSlotModel> BY_DAY_AND_LEG =
      Comparator.comparing((ScheduleSlotModel slot) -> slot.getWeekday())
          .thenComparing(slot -> slot.getLeg());

  private final InstallmentMapper installmentMapper;

  public ContractTermsSnapshotMapper(InstallmentMapper installmentMapper) {
    this.installmentMapper = installmentMapper;
  }

  public TermsSnapshot toSnapshot(
      ContractModel contract,
      ContractPartiesDTO parties,
      ContractGenerationRequestDTO request,
      Instant generatedAt) {
    return new TermsSnapshot(
        TermsSnapshot.CURRENT_VERSION,
        contract.getToken(),
        new TermsSnapshot.Client(
            parties.client().getName(),
            parties.client().getDocument(),
            parties.client().getEmail(),
            parties.client().getPhone(),
            toAddress(parties.clientAddress())),
        new TermsSnapshot.Driver(
            parties.driver().getUser().getName(),
            parties.driver().getUser().getDocument(),
            parties.driver().getCnpj(),
            toAddress(parties.driverAddress()),
            parties.cnhCategory()),
        toVehicle(request.vehicle()),
        request.credentials().stream()
            .map(
                credential ->
                    new TermsSnapshot.Credential(
                        credential.requirement(), credential.number(), credential.validUntil()))
            .toList(),
        contract.getItems().stream().map(item -> toItem(item)).toList(),
        toTerms(contract, request),
        new TermsSnapshot.Proposal(
            request.proposal().token(),
            request.proposal().version(),
            request.proposal().acceptedAt()),
        new TermsSnapshot.Consent(request.childDataConsentAt()),
        generatedAt);
  }

  TermsSnapshot.Item toItem(ContractItemModel item) {
    ContractItemModel.Snapshot registry = item.getSnapshot();
    return new TermsSnapshot.Item(
        registry.dependent().name(),
        registry.dependent().birthDate(),
        registry.school().name(),
        new TermsSnapshot.Address(
            item.getPickupZipCode(),
            item.getPickupStreet(),
            item.getPickupNumber(),
            item.getPickupComplement(),
            item.getPickupNeighborhood(),
            registry.pickup().cityName(),
            registry.pickup().stateUf()),
        item.getSchedule().getSlots().stream()
            .sorted(BY_DAY_AND_LEG)
            .map(
                slot ->
                    new TermsSnapshot.Slot(
                        slot.getWeekday(), slot.getLeg(), slot.getShift(), slot.getPickupTime()))
            .toList());
  }

  TermsSnapshot.Terms toTerms(ContractModel contract, ContractGenerationRequestDTO request) {
    return new TermsSnapshot.Terms(
        contract.getStartsOn(),
        contract.getEndsOn(),
        contract.getTotalAmount(),
        contract.getInstallments(),
        installmentMapper.amountOf(contract.getTotalAmount(), contract.getInstallments()),
        installmentMapper.lastAmountOf(contract.getTotalAmount(), contract.getInstallments()),
        contract.getDueDay(),
        request.enrollmentFee(),
        request.adjustmentPolicy(),
        request.cancellationPolicy());
  }

  TermsSnapshot.Vehicle toVehicle(ContractGenerationRequestDTO.Vehicle vehicle) {
    return new TermsSnapshot.Vehicle(
        vehicle.plate(),
        vehicle.brand(),
        vehicle.model(),
        vehicle.manufactureYear(),
        vehicle.color(),
        vehicle.capacity());
  }

  TermsSnapshot.Address toAddress(AddressModel address) {
    return new TermsSnapshot.Address(
        address.getZipCode(),
        address.getStreet(),
        address.getNumber(),
        address.getComplement(),
        address.getNeighborhood(),
        address.getCity().getName(),
        address.getCity().getState().getUf());
  }
}
