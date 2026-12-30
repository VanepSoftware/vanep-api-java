package br.com.vanep.competingnegotiation.service;

import br.com.vanep.contract.dto.DependentSlotDTO;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.schedule.model.ScheduleSlotModel;
import br.com.vanep.servicerequest.model.ServiceRequestDayModel;
import br.com.vanep.servicerequest.model.ServiceRequestItemModel;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import br.com.vanep.shared.enums.RouteLeg;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class CompetingNegotiationPolicy {

  public List<ServiceRequestModel> findCompetingRequests(
      ContractModel signedContract,
      Collection<ContractItemModel> signedItems,
      Collection<ServiceRequestModel> candidates) {
    Set<DependentSlotDTO> takenSlots = slotsOf(signedItems);
    if (takenSlots.isEmpty()) {
      return List.of();
    }
    Long signedLinkId = signedContract.getClientDriver().getId();
    LocalDate endsOn = signedContract.getEndsOn();
    return candidates.stream()
        .filter(request -> !Objects.equals(request.getClientDriver().getId(), signedLinkId))
        .filter(request -> !request.getDesiredStartDate().isAfter(endsOn))
        .filter(request -> sharesAnySlot(request, takenSlots))
        .toList();
  }

  public List<ContractModel> findCompetingContracts(
      ContractModel signedContract,
      Collection<ContractItemModel> signedItems,
      Collection<ContractModel> candidates) {
    Set<DependentSlotDTO> takenSlots = slotsOf(signedItems);
    if (takenSlots.isEmpty()) {
      return List.of();
    }
    Long signedLinkId = signedContract.getClientDriver().getId();
    LocalDate startsOn = signedContract.getStartsOn();
    LocalDate endsOn = signedContract.getEndsOn();
    return candidates.stream()
        .filter(candidate -> !Objects.equals(candidate.getId(), signedContract.getId()))
        .filter(candidate -> !Objects.equals(candidate.getClientDriver().getId(), signedLinkId))
        .filter(candidate -> termsOverlap(startsOn, endsOn, candidate))
        .filter(candidate -> sharesAnySlot(candidate.getItems(), takenSlots))
        .toList();
  }

  Set<DependentSlotDTO> slotsOf(Collection<ContractItemModel> items) {
    Set<DependentSlotDTO> slots = new HashSet<>();
    for (ContractItemModel item : items) {
      for (ScheduleSlotModel slot : item.getSchedule().getSlots()) {
        slots.add(new DependentSlotDTO(item.getDependentId(), slot.getWeekday(), slot.getLeg()));
      }
    }
    return slots;
  }

  boolean sharesAnySlot(ServiceRequestModel request, Set<DependentSlotDTO> takenSlots) {
    for (ServiceRequestItemModel item : request.getItems()) {
      Long dependentId = item.getDependentId();
      for (ServiceRequestDayModel day : item.getDays()) {
        if (day.isNeedsOutbound()
            && takenSlots.contains(
                new DependentSlotDTO(dependentId, day.getWeekday(), RouteLeg.OUTBOUND))) {
          return true;
        }
        if (day.isNeedsReturn()
            && takenSlots.contains(
                new DependentSlotDTO(dependentId, day.getWeekday(), RouteLeg.RETURN))) {
          return true;
        }
      }
    }
    return false;
  }

  boolean sharesAnySlot(Collection<ContractItemModel> items, Set<DependentSlotDTO> takenSlots) {
    for (ContractItemModel item : items) {
      Long dependentId = item.getDependentId();
      for (ScheduleSlotModel slot : item.getSchedule().getSlots()) {
        if (takenSlots.contains(
            new DependentSlotDTO(dependentId, slot.getWeekday(), slot.getLeg()))) {
          return true;
        }
      }
    }
    return false;
  }

  boolean termsOverlap(LocalDate startsOn, LocalDate endsOn, ContractModel candidate) {
    return !candidate.getStartsOn().isAfter(endsOn) && !candidate.getEndsOn().isBefore(startsOn);
  }
}
