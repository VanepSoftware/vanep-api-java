package br.com.vanep.servicerequest.service;

import br.com.vanep.contract.dto.DependentSlotDTO;
import br.com.vanep.servicerequest.dto.TakenSlotResponseDTO;
import br.com.vanep.servicerequest.model.ServiceRequestDayModel;
import br.com.vanep.servicerequest.model.ServiceRequestItemModel;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import br.com.vanep.shared.enums.RouteLeg;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
public class ServiceRequestSlotPolicy {

  public List<TakenSlotResponseDTO> findTakenSlots(
      ServiceRequestModel draft,
      Collection<DependentSlotDTO> contractedSlots,
      Map<Long, String> dependentTokensById) {
    if (contractedSlots.isEmpty()) {
      return List.of();
    }
    Set<DependentSlotDTO> taken = Set.copyOf(contractedSlots);
    List<TakenSlotResponseDTO> conflicts = new ArrayList<>();
    for (ServiceRequestItemModel item : draft.getItems()) {
      Long dependentId = item.getDependentId();
      String dependentToken = Objects.requireNonNull(dependentTokensById.get(dependentId));
      List<ServiceRequestDayModel> orderedDays =
          item.getDays().stream().sorted(Comparator.comparing(day -> day.getWeekday())).toList();
      for (ServiceRequestDayModel day : orderedDays) {
        if (day.isNeedsOutbound()
            && taken.contains(
                new DependentSlotDTO(dependentId, day.getWeekday(), RouteLeg.OUTBOUND))) {
          conflicts.add(
              new TakenSlotResponseDTO(dependentToken, day.getWeekday(), RouteLeg.OUTBOUND));
        }
        if (day.isNeedsReturn()
            && taken.contains(
                new DependentSlotDTO(dependentId, day.getWeekday(), RouteLeg.RETURN))) {
          conflicts.add(
              new TakenSlotResponseDTO(dependentToken, day.getWeekday(), RouteLeg.RETURN));
        }
      }
    }
    return List.copyOf(conflicts);
  }
}
