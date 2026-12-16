package br.com.vanep.servicerequest.service;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.contract.dto.DependentSlotDTO;
import br.com.vanep.servicerequest.dto.TakenSlotResponseDTO;
import br.com.vanep.servicerequest.model.ServiceRequestDayModel;
import br.com.vanep.servicerequest.model.ServiceRequestItemModel;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.shared.enums.SchoolShift;
import java.time.DayOfWeek;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ServiceRequestSlotPolicyTest {

  private final ServiceRequestSlotPolicy policy = new ServiceRequestSlotPolicy();

  @Test
  void matchesOutboundWithOutboundAndReturnWithReturn() {
    ServiceRequestModel draft =
        draftOf(
            itemOf(
                21L,
                dayOf(DayOfWeek.MONDAY, true, true),
                dayOf(DayOfWeek.TUESDAY, false, true),
                dayOf(DayOfWeek.WEDNESDAY, true, false)));

    List<TakenSlotResponseDTO> taken =
        policy.findTakenSlots(
            draft,
            List.of(
                new DependentSlotDTO(21L, DayOfWeek.MONDAY, RouteLeg.OUTBOUND),
                new DependentSlotDTO(21L, DayOfWeek.TUESDAY, RouteLeg.RETURN),
                new DependentSlotDTO(21L, DayOfWeek.WEDNESDAY, RouteLeg.RETURN)),
            Map.of(21L, "pedro"));

    assertThat(taken)
        .containsExactly(
            new TakenSlotResponseDTO("pedro", DayOfWeek.MONDAY, RouteLeg.OUTBOUND),
            new TakenSlotResponseDTO("pedro", DayOfWeek.TUESDAY, RouteLeg.RETURN));
  }

  @Test
  void returnsEmptyWhenOnlyFreeLegsOrOtherDaysAreRequested() {
    ServiceRequestModel draft =
        draftOf(
            itemOf(
                21L, dayOf(DayOfWeek.MONDAY, false, true), dayOf(DayOfWeek.WEDNESDAY, true, true)));

    List<TakenSlotResponseDTO> taken =
        policy.findTakenSlots(
            draft,
            List.of(
                new DependentSlotDTO(21L, DayOfWeek.MONDAY, RouteLeg.OUTBOUND),
                new DependentSlotDTO(21L, DayOfWeek.TUESDAY, RouteLeg.RETURN)),
            Map.of(21L, "pedro"));

    assertThat(taken).isEmpty();
  }

  @Test
  void returnsOnlyTheConflictingSiblingSlots() {
    ServiceRequestModel draft =
        draftOf(
            itemOf(21L, dayOf(DayOfWeek.MONDAY, true, true)),
            itemOf(22L, dayOf(DayOfWeek.TUESDAY, true, true)));

    List<TakenSlotResponseDTO> taken =
        policy.findTakenSlots(
            draft,
            List.of(new DependentSlotDTO(22L, DayOfWeek.TUESDAY, RouteLeg.RETURN)),
            Map.of(21L, "pedro", 22L, "ana"));

    assertThat(taken)
        .containsExactly(new TakenSlotResponseDTO("ana", DayOfWeek.TUESDAY, RouteLeg.RETURN));
  }

  @Test
  void returnsEmptyWhenThereAreNoContractedSlots() {
    ServiceRequestModel draft = draftOf(itemOf(21L, dayOf(DayOfWeek.MONDAY, true, true)));

    assertThat(policy.findTakenSlots(draft, List.of(), Map.of(21L, "pedro"))).isEmpty();
  }

  @Test
  void ordersConflictsByWeekdayAndOutboundBeforeReturnAndDeduplicatesContractedSlots() {
    ServiceRequestModel draft =
        draftOf(
            itemOf(
                21L, dayOf(DayOfWeek.WEDNESDAY, true, true), dayOf(DayOfWeek.MONDAY, true, true)),
            itemOf(22L, dayOf(DayOfWeek.TUESDAY, true, false)));

    List<TakenSlotResponseDTO> taken =
        policy.findTakenSlots(
            draft,
            List.of(
                new DependentSlotDTO(21L, DayOfWeek.WEDNESDAY, RouteLeg.RETURN),
                new DependentSlotDTO(21L, DayOfWeek.MONDAY, RouteLeg.RETURN),
                new DependentSlotDTO(21L, DayOfWeek.MONDAY, RouteLeg.OUTBOUND),
                new DependentSlotDTO(21L, DayOfWeek.MONDAY, RouteLeg.OUTBOUND),
                new DependentSlotDTO(22L, DayOfWeek.TUESDAY, RouteLeg.OUTBOUND)),
            Map.of(21L, "pedro", 22L, "ana"));

    assertThat(taken)
        .containsExactly(
            new TakenSlotResponseDTO("pedro", DayOfWeek.MONDAY, RouteLeg.OUTBOUND),
            new TakenSlotResponseDTO("pedro", DayOfWeek.MONDAY, RouteLeg.RETURN),
            new TakenSlotResponseDTO("pedro", DayOfWeek.WEDNESDAY, RouteLeg.RETURN),
            new TakenSlotResponseDTO("ana", DayOfWeek.TUESDAY, RouteLeg.OUTBOUND));
  }

  private ServiceRequestModel draftOf(ServiceRequestItemModel... items) {
    ServiceRequestModel draft = new ServiceRequestModel();
    for (ServiceRequestItemModel item : items) {
      draft.addItem(item);
    }
    return draft;
  }

  private ServiceRequestItemModel itemOf(Long dependentId, ServiceRequestDayModel... days) {
    ServiceRequestItemModel item = new ServiceRequestItemModel();
    item.setDependentId(dependentId);
    for (ServiceRequestDayModel day : days) {
      item.addDay(day);
    }
    return item;
  }

  private ServiceRequestDayModel dayOf(
      DayOfWeek weekday, boolean needsOutbound, boolean needsReturn) {
    ServiceRequestDayModel day = new ServiceRequestDayModel();
    day.setWeekday(weekday);
    day.setSchoolShift(SchoolShift.MORNING);
    day.setNeedsOutbound(needsOutbound);
    day.setNeedsReturn(needsReturn);
    return day;
  }
}
