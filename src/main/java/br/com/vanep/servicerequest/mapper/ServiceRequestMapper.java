package br.com.vanep.servicerequest.mapper;

import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.address.model.AddressModel;
import br.com.vanep.dependent.model.DependentModel;
import br.com.vanep.proposal.dto.ProposalSummaryResponseDTO;
import br.com.vanep.school.model.SchoolModel;
import br.com.vanep.servicerequest.dto.ServiceRequestClientItemResponseDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestClientResponseDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestDayRequestDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestDayResponseDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestDriverItemResponseDTO;
import br.com.vanep.servicerequest.dto.ServiceRequestDriverResponseDTO;
import br.com.vanep.servicerequest.model.ServiceRequestDayModel;
import br.com.vanep.servicerequest.model.ServiceRequestItemModel;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import br.com.vanep.shared.enums.SchoolShift;
import br.com.vanep.shared.text.PersonNames;
import br.com.vanep.shared.time.PersonAges;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

@Component
public class ServiceRequestMapper {

  public ServiceRequestItemModel toItemModel(
      DependentModel dependent, SchoolModel school, AddressModel pickup) {
    ServiceRequestItemModel item = new ServiceRequestItemModel();
    item.setDependentId(dependent.getId());
    item.setSchoolId(school.getId());
    item.setPickupCityId(pickup.getCity().getId());
    item.setSnapshot(toItemSnapshot(dependent, school, pickup));
    return item;
  }

  public ServiceRequestItemModel.Snapshot toItemSnapshot(
      DependentModel dependent, SchoolModel school, AddressModel pickup) {
    return new ServiceRequestItemModel.Snapshot(
        ServiceRequestItemModel.Snapshot.CURRENT_VERSION,
        new ServiceRequestItemModel.Snapshot.Dependent(
            dependent.getName(), dependent.getBirthDate()),
        new ServiceRequestItemModel.Snapshot.School(school.getName()),
        new ServiceRequestItemModel.Snapshot.Pickup(
            pickup.getCity().getName(),
            pickup.getCity().getState().getUf(),
            pickup.getNeighborhood()));
  }

  public ServiceRequestDayModel toDayModel(
      ServiceRequestDayRequestDTO request, SchoolShift schoolShift) {
    ServiceRequestDayModel day = new ServiceRequestDayModel();
    day.setWeekday(request.weekday());
    day.setSchoolShift(schoolShift);
    day.setNeedsOutbound(request.needsOutbound());
    day.setNeedsReturn(request.needsReturn());
    return day;
  }

  public ServiceRequestClientResponseDTO toClientResponse(
      ServiceRequestModel request,
      Map<Long, String> dependentTokens,
      @Nullable ProposalSummaryResponseDTO currentProposal,
      @Nullable String conversationToken) {
    return new ServiceRequestClientResponseDTO(
        request.getToken(),
        request.getClientDriver().getToken(),
        conversationToken,
        request.getClientDriver().getDriver().getToken(),
        request.getClientDriver().getDriver().getDisplayName(),
        request.getClientDriver().getDriver().getRating(),
        request.getStatus(),
        request.getDesiredStartDate(),
        request.getNotes(),
        request.getDeclineReason(),
        request.getDeclineNote(),
        request.getWithdrawalReason(),
        request.getExpiresAt(),
        currentProposal,
        itemsInOrder(request).stream()
            .map(item -> toClientItemResponse(item, dependentTokens))
            .toList(),
        request.getCreatedAt(),
        request.getUpdatedAt());
  }

  public ServiceRequestDriverResponseDTO toDriverResponse(
      ServiceRequestModel request,
      Map<Long, String> dependentTokens,
      Map<Long, AddressResponseDTO> schoolAddresses,
      LocalDate today,
      @Nullable ProposalSummaryResponseDTO currentProposal,
      @Nullable String conversationToken) {
    return new ServiceRequestDriverResponseDTO(
        request.getToken(),
        request.getClientDriver().getToken(),
        conversationToken,
        PersonNames.findFirstName(request.getClientDriver().getClient().getUser().getName()),
        request.getStatus(),
        request.getDesiredStartDate(),
        request.getNotes(),
        request.getDeclineReason(),
        request.getDeclineNote(),
        request.getWithdrawalReason(),
        request.getOpenedAt(),
        request.getExpiresAt(),
        currentProposal,
        itemsInOrder(request).stream()
            .map(item -> toDriverItemResponse(item, dependentTokens, schoolAddresses, today))
            .toList(),
        request.getCreatedAt(),
        request.getUpdatedAt());
  }

  ServiceRequestClientItemResponseDTO toClientItemResponse(
      ServiceRequestItemModel item, Map<Long, String> dependentTokens) {
    ServiceRequestItemModel.Snapshot snapshot = item.getSnapshot();
    return new ServiceRequestClientItemResponseDTO(
        dependentTokens.get(item.getDependentId()),
        snapshot.dependent().name(),
        snapshot.dependent().birthDate(),
        snapshot.school().name(),
        snapshot.pickup().cityName(),
        snapshot.pickup().stateUf(),
        snapshot.pickup().neighborhood(),
        toDayResponses(item));
  }

  ServiceRequestDriverItemResponseDTO toDriverItemResponse(
      ServiceRequestItemModel item,
      Map<Long, String> dependentTokens,
      Map<Long, AddressResponseDTO> schoolAddresses,
      LocalDate today) {
    ServiceRequestItemModel.Snapshot snapshot = item.getSnapshot();
    AddressResponseDTO schoolAddress =
        item.getSchoolId() == null ? null : schoolAddresses.get(item.getSchoolId());
    return new ServiceRequestDriverItemResponseDTO(
        dependentTokens.get(item.getDependentId()),
        PersonNames.findFirstName(snapshot.dependent().name()),
        PersonAges.ageOn(snapshot.dependent().birthDate(), today),
        snapshot.school().name(),
        schoolAddress,
        snapshot.pickup().cityName(),
        snapshot.pickup().stateUf(),
        snapshot.pickup().neighborhood(),
        toDayResponses(item));
  }

  List<ServiceRequestItemModel> itemsInOrder(ServiceRequestModel request) {
    return request.getItems().stream().sorted(Comparator.comparing(item -> item.getId())).toList();
  }

  List<ServiceRequestDayResponseDTO> toDayResponses(ServiceRequestItemModel item) {
    return item.getDays().stream()
        .sorted(Comparator.comparing(day -> day.getWeekday()))
        .map(
            day ->
                new ServiceRequestDayResponseDTO(
                    day.getWeekday(),
                    day.getSchoolShift(),
                    day.isNeedsOutbound(),
                    day.isNeedsReturn()))
        .toList();
  }
}
