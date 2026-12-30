package br.com.vanep.proposal.mapper;

import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.proposal.dto.PendingCredentialResponseDTO;
import br.com.vanep.proposal.dto.ProposalAdjustmentRequestDTO;
import br.com.vanep.proposal.dto.ProposalAdjustmentSuggestionDTO;
import br.com.vanep.proposal.dto.ProposalContractResponseDTO;
import br.com.vanep.proposal.dto.ProposalItemRequestDTO;
import br.com.vanep.proposal.dto.ProposalResponseDTO;
import br.com.vanep.proposal.dto.ProposalSummaryResponseDTO;
import br.com.vanep.proposal.enums.ProposalAdjustmentField;
import br.com.vanep.proposal.enums.ProposalStatus;
import br.com.vanep.proposal.model.ProposalAdjustmentModel;
import br.com.vanep.proposal.model.ProposalItemModel;
import br.com.vanep.proposal.model.ProposalModel;
import br.com.vanep.proposal.repository.ProposalRepository;
import br.com.vanep.schedule.dto.ScheduleSlotRequestDTO;
import br.com.vanep.schedule.mapper.ScheduleMapper;
import br.com.vanep.schedule.model.ScheduleModel;
import br.com.vanep.schooltransportcredential.dto.SchoolTransportCredentialsDTO;
import br.com.vanep.servicerequest.model.ServiceRequestItemModel;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import br.com.vanep.shared.mapper.InstallmentMapper;
import br.com.vanep.shared.text.PersonNames;
import br.com.vanep.shared.time.PersonAges;
import br.com.vanep.vehicle.model.VehicleModel;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class ProposalMapper {

  private final ScheduleMapper scheduleMapper;
  private final InstallmentMapper installmentMapper;

  public ProposalMapper(ScheduleMapper scheduleMapper, InstallmentMapper installmentMapper) {
    this.scheduleMapper = scheduleMapper;
    this.installmentMapper = installmentMapper;
  }

  public ProposalModel.Snapshot toSnapshot(VehicleModel vehicle) {
    return new ProposalModel.Snapshot(
        ProposalModel.Snapshot.CURRENT_VERSION,
        new ProposalModel.Snapshot.Vehicle(
            vehicle.getPlate(),
            vehicle.getBrand(),
            vehicle.getModel(),
            vehicle.getManufactureYear(),
            vehicle.getColor(),
            vehicle.getCapacity()));
  }

  public ProposalItemModel toItemModel(@Nullable Long dependentId, ScheduleModel schedule) {
    ProposalItemModel item = new ProposalItemModel();
    item.setDependentId(dependentId);
    item.setSchedule(schedule);
    return item;
  }

  public ProposalAdjustmentModel toAdjustmentModel(
      Long proposalId,
      ProposalAdjustmentRequestDTO request,
      Map<String, Long> dependentIdsByToken) {
    ProposalAdjustmentModel adjustment = new ProposalAdjustmentModel();
    adjustment.setProposalId(proposalId);
    adjustment.setField(request.field());
    adjustment.setSuggestion(
        toSuggestion(request.field(), request.suggestion(), dependentIdsByToken));
    adjustment.setNote(stripToNull(request.note()));
    return adjustment;
  }

  ProposalAdjustmentModel.@Nullable Suggestion toSuggestion(
      ProposalAdjustmentField field,
      @Nullable ProposalAdjustmentSuggestionDTO suggestion,
      Map<String, Long> dependentIdsByToken) {
    if (suggestion == null) {
      return null;
    }
    return switch (field) {
      case PRICE ->
          new ProposalAdjustmentModel.Suggestion.Price(
              Objects.requireNonNull(suggestion.installmentAmount()));
      case INSTALLMENTS ->
          new ProposalAdjustmentModel.Suggestion.Installments(
              Objects.requireNonNull(suggestion.installments()));
      case PERIOD ->
          new ProposalAdjustmentModel.Suggestion.Period(
              Objects.requireNonNull(suggestion.startsOn()),
              Objects.requireNonNull(suggestion.endsOn()));
      case SCHEDULE ->
          new ProposalAdjustmentModel.Suggestion.Schedule(
              Objects.requireNonNull(suggestion.students()).stream()
                  .map(student -> toSuggestedStudent(student, dependentIdsByToken))
                  .toList());
      case OTHER -> null;
    };
  }

  ProposalAdjustmentModel.Suggestion.Student toSuggestedStudent(
      ProposalItemRequestDTO student, Map<String, Long> dependentIdsByToken) {
    return new ProposalAdjustmentModel.Suggestion.Student(
        Objects.requireNonNull(dependentIdsByToken.get(student.dependentToken())),
        student.slots().stream()
            .map(
                slot ->
                    new ProposalAdjustmentModel.Suggestion.Slot(
                        slot.weekday(), slot.leg(), slot.shift(), slot.pickupTime()))
            .toList());
  }

  public ProposalResponseDTO toClientResponse(
      ProposalModel proposal,
      ServiceRequestModel request,
      Map<Long, String> dependentTokens,
      Map<Long, AddressResponseDTO> schoolAddresses,
      Map<Long, AddressResponseDTO> pickupAddresses,
      List<ProposalAdjustmentModel> adjustments,
      @Nullable String contractToken,
      List<PendingCredentialResponseDTO> pendingCredentials) {
    Map<Long, ServiceRequestItemModel> requestedItems = requestedItemsOf(request);
    return toResponse(
        proposal,
        request,
        dependentTokens,
        adjustments,
        null,
        contractToken,
        !pendingCredentials.isEmpty(),
        null,
        item ->
            toClientItemResponse(
                item, requestedItems, dependentTokens, schoolAddresses, pickupAddresses));
  }

  public ProposalResponseDTO toDriverResponse(
      ProposalModel proposal,
      ServiceRequestModel request,
      Map<Long, String> dependentTokens,
      Map<Long, AddressResponseDTO> schoolAddresses,
      LocalDate today,
      List<ProposalAdjustmentModel> adjustments,
      @Nullable String vehicleToken,
      @Nullable String contractToken,
      List<PendingCredentialResponseDTO> pendingCredentials) {
    Map<Long, ServiceRequestItemModel> requestedItems = requestedItemsOf(request);
    return toResponse(
        proposal,
        request,
        dependentTokens,
        adjustments,
        toVehicleResponse(vehicleToken, proposal.getSnapshot().vehicle()),
        contractToken,
        !pendingCredentials.isEmpty(),
        pendingCredentials,
        item ->
            toDriverItemResponse(item, requestedItems, dependentTokens, schoolAddresses, today));
  }

  ProposalResponseDTO toResponse(
      ProposalModel proposal,
      ServiceRequestModel request,
      Map<Long, String> dependentTokens,
      List<ProposalAdjustmentModel> adjustments,
      ProposalResponseDTO.@Nullable Vehicle vehicle,
      @Nullable String contractToken,
      boolean awaitingCredentials,
      @Nullable List<PendingCredentialResponseDTO> pendingCredentials,
      Function<ProposalItemModel, ProposalResponseDTO.Item> toItem) {
    return new ProposalResponseDTO(
        proposal.getToken(),
        request.getToken(),
        proposal.getClientDriver().getToken(),
        proposal.getClientDriver().getDriver().getWaitToleranceMinutes(),
        proposal.getVersion(),
        proposal.getStatus(),
        proposal.getValidUntil(),
        proposal.getStartsOn(),
        proposal.getEndsOn(),
        proposal.getTotalAmount(),
        proposal.getInstallments(),
        installmentMapper.amountOf(proposal.getTotalAmount(), proposal.getInstallments()),
        installmentMapper.lastAmountOf(proposal.getTotalAmount(), proposal.getInstallments()),
        proposal.getDueDay(),
        proposal.getEnrollmentFee(),
        proposal.getAdjustmentPolicy(),
        proposal.getCancellationPolicy(),
        vehicle,
        proposal.getMessage(),
        proposal.getDeclineReason(),
        proposal.getDeclineNote(),
        proposal.getAcceptedAt(),
        contractToken,
        awaitingCredentials,
        pendingCredentials,
        proposal.getItems().stream()
            .sorted(Comparator.comparing(item -> item.getId()))
            .map(toItem)
            .toList(),
        toAdjustmentResponses(adjustments, dependentTokens),
        proposal.getCreatedAt(),
        proposal.getUpdatedAt());
  }

  public List<PendingCredentialResponseDTO> toPendingCredentials(
      SchoolTransportCredentialsDTO credentials) {
    return credentials.failed().stream()
        .sorted()
        .map(
            requirement ->
                new PendingCredentialResponseDTO(
                    requirement, credentials.inReview().contains(requirement)))
        .toList();
  }

  public ProposalSummaryResponseDTO toClientSummaryResponse(
      ProposalRepository.CurrentProposalRow row,
      List<PendingCredentialResponseDTO> pendingCredentials,
      List<ProposalAdjustmentModel> pendingAdjustments,
      Map<Long, String> dependentTokens) {
    return toSummaryResponse(
        row,
        !pendingCredentials.isEmpty(),
        null,
        pendingAdjustments,
        dependentTokens,
        contractOf(row));
  }

  public ProposalSummaryResponseDTO toDriverSummaryResponse(
      ProposalRepository.CurrentProposalRow row,
      List<PendingCredentialResponseDTO> pendingCredentials,
      List<ProposalAdjustmentModel> pendingAdjustments,
      Map<Long, String> dependentTokens) {
    return toSummaryResponse(
        row,
        !pendingCredentials.isEmpty(),
        pendingCredentials,
        pendingAdjustments,
        dependentTokens,
        null);
  }

  ProposalSummaryResponseDTO toSummaryResponse(
      ProposalRepository.CurrentProposalRow row,
      boolean awaitingCredentials,
      @Nullable List<PendingCredentialResponseDTO> pendingCredentials,
      List<ProposalAdjustmentModel> pendingAdjustments,
      Map<Long, String> dependentTokens,
      @Nullable ProposalContractResponseDTO contract) {
    return new ProposalSummaryResponseDTO(
        row.getToken(),
        row.getVersion(),
        row.getStatus(),
        row.getTotalAmount(),
        row.getInstallments(),
        installmentMapper.amountOf(row.getTotalAmount(), row.getInstallments()),
        installmentMapper.lastAmountOf(row.getTotalAmount(), row.getInstallments()),
        row.getValidUntil(),
        row.getStartsOn(),
        toAdjustmentResponses(pendingAdjustments, dependentTokens),
        awaitingCredentials,
        pendingCredentials,
        pendingAdjustments.isEmpty() && row.getStatus() == ProposalStatus.SENT
            ? row.getKeptAt()
            : null,
        contract);
  }

  @Nullable ProposalContractResponseDTO contractOf(ProposalRepository.CurrentProposalRow row) {
    String token = row.getContractToken();
    ContractStatus status = row.getContractStatus();
    if (token == null || status == null) {
      return null;
    }
    return new ProposalContractResponseDTO(token, status, row.getContractCancelReason());
  }

  ProposalResponseDTO.Item toClientItemResponse(
      ProposalItemModel item,
      Map<Long, ServiceRequestItemModel> requestedItems,
      Map<Long, String> dependentTokens,
      Map<Long, AddressResponseDTO> schoolAddresses,
      Map<Long, AddressResponseDTO> pickupAddresses) {
    Long dependentId = item.getDependentId();
    ServiceRequestItemModel requested =
        dependentId == null ? null : requestedItems.get(dependentId);
    String fullName = requested == null ? null : requested.getSnapshot().dependent().name();
    return toItemResponse(
        item,
        requested,
        dependentId == null ? null : dependentTokens.get(dependentId),
        fullName,
        fullName == null ? null : PersonNames.findFirstName(fullName),
        null,
        schoolAddresses,
        dependentId == null ? null : pickupAddresses.get(dependentId));
  }

  ProposalResponseDTO.Item toDriverItemResponse(
      ProposalItemModel item,
      Map<Long, ServiceRequestItemModel> requestedItems,
      Map<Long, String> dependentTokens,
      Map<Long, AddressResponseDTO> schoolAddresses,
      LocalDate today) {
    Long dependentId = item.getDependentId();
    ServiceRequestItemModel requested =
        dependentId == null ? null : requestedItems.get(dependentId);
    String fullName = requested == null ? null : requested.getSnapshot().dependent().name();
    Integer age =
        requested == null
            ? null
            : PersonAges.ageOn(requested.getSnapshot().dependent().birthDate(), today);
    return toItemResponse(
        item,
        requested,
        dependentId == null ? null : dependentTokens.get(dependentId),
        null,
        fullName == null ? null : PersonNames.findFirstName(fullName),
        age,
        schoolAddresses,
        null);
  }

  ProposalResponseDTO.Item toItemResponse(
      ProposalItemModel item,
      @Nullable ServiceRequestItemModel requested,
      @Nullable String dependentToken,
      @Nullable String fullName,
      @Nullable String firstName,
      @Nullable Integer dependentAge,
      Map<Long, AddressResponseDTO> schoolAddresses,
      @Nullable AddressResponseDTO pickupAddress) {
    String schoolName = requested == null ? null : requested.getSnapshot().school().name();
    AddressResponseDTO schoolAddress =
        requested == null || requested.getSchoolId() == null
            ? null
            : schoolAddresses.get(requested.getSchoolId());
    String pickupNeighborhood =
        requested == null ? null : requested.getSnapshot().pickup().neighborhood();
    String pickupCityName = requested == null ? null : requested.getSnapshot().pickup().cityName();
    String pickupStateUf = requested == null ? null : requested.getSnapshot().pickup().stateUf();
    return new ProposalResponseDTO.Item(
        dependentToken,
        fullName,
        firstName,
        dependentAge,
        schoolName,
        schoolAddress,
        pickupNeighborhood,
        pickupCityName,
        pickupStateUf,
        pickupAddress,
        scheduleMapper.toSlotResponses(item.getSchedule()));
  }

  ProposalResponseDTO.Vehicle toVehicleResponse(
      @Nullable String token, ProposalModel.Snapshot.Vehicle vehicle) {
    return new ProposalResponseDTO.Vehicle(
        token,
        vehicle.plate(),
        vehicle.brand(),
        vehicle.model(),
        vehicle.manufactureYear(),
        vehicle.color(),
        vehicle.capacity());
  }

  List<ProposalResponseDTO.Adjustment> toAdjustmentResponses(
      List<ProposalAdjustmentModel> adjustments, Map<Long, String> dependentTokens) {
    return adjustments.stream()
        .map(adjustment -> toAdjustmentResponse(adjustment, dependentTokens))
        .toList();
  }

  ProposalResponseDTO.Adjustment toAdjustmentResponse(
      ProposalAdjustmentModel adjustment, Map<Long, String> dependentTokens) {
    return new ProposalResponseDTO.Adjustment(
        adjustment.getField(),
        adjustment.getSuggestion() == null
            ? null
            : toSuggestionResponse(adjustment.getSuggestion(), dependentTokens),
        adjustment.getNote(),
        adjustment.getCreatedAt(),
        adjustment.getAnsweredAt());
  }

  ProposalAdjustmentSuggestionDTO toSuggestionResponse(
      ProposalAdjustmentModel.Suggestion suggestion, Map<Long, String> dependentTokens) {
    return switch (suggestion) {
      case ProposalAdjustmentModel.Suggestion.Price(var installmentAmount) ->
          ProposalAdjustmentSuggestionDTO.ofPrice(installmentAmount);
      case ProposalAdjustmentModel.Suggestion.Installments(var installments) ->
          ProposalAdjustmentSuggestionDTO.ofInstallments(installments);
      case ProposalAdjustmentModel.Suggestion.Period(var startsOn, var endsOn) ->
          ProposalAdjustmentSuggestionDTO.ofPeriod(startsOn, endsOn);
      case ProposalAdjustmentModel.Suggestion.Schedule(var students) ->
          ProposalAdjustmentSuggestionDTO.ofSchedule(
              students.stream()
                  .map(student -> toSuggestedStudentResponse(student, dependentTokens))
                  .toList());
    };
  }

  ProposalItemRequestDTO toSuggestedStudentResponse(
      ProposalAdjustmentModel.Suggestion.Student student, Map<Long, String> dependentTokens) {
    return new ProposalItemRequestDTO(
        dependentTokens.get(student.dependentId()),
        student.slots().stream()
            .map(
                slot ->
                    new ScheduleSlotRequestDTO(
                        slot.weekday(), slot.leg(), slot.shift(), slot.pickupTime()))
            .toList());
  }

  Map<Long, ServiceRequestItemModel> requestedItemsOf(ServiceRequestModel request) {
    return request.getItems().stream()
        .collect(Collectors.toMap(item -> item.getDependentId(), item -> item));
  }

  @Nullable String stripToNull(@Nullable String value) {
    return StringUtils.hasText(value) ? value.strip() : null;
  }
}
