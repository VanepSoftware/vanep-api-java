package br.com.vanep.competingnegotiation.service;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.vanep.clientdriver.model.ClientDriverModel;
import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.contract.model.ContractModel;
import br.com.vanep.schedule.model.ScheduleModel;
import br.com.vanep.schedule.model.ScheduleSlotModel;
import br.com.vanep.servicerequest.model.ServiceRequestDayModel;
import br.com.vanep.servicerequest.model.ServiceRequestItemModel;
import br.com.vanep.servicerequest.model.ServiceRequestModel;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.shared.enums.RouteLeg;
import br.com.vanep.shared.enums.SchoolShift;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;

class CompetingNegotiationPolicyTest {

  private static final LocalDate START = LocalDate.of(2027, 2, 1);
  private static final LocalDate END = LocalDate.of(2027, 12, 15);

  private final CompetingNegotiationPolicy policy = new CompetingNegotiationPolicy();

  @Test
  void matchesCompetingRequestsBySlotAndDesiredStartDateAndWholeSiblingRequest() {
    ContractModel signed =
        contract(1L, 10L, START, END, contractItem(21L, DayOfWeek.MONDAY, RouteLeg.OUTBOUND));

    ServiceRequestModel overlapping =
        request(
            100L,
            20L,
            LocalDate.of(2027, 3, 1),
            requestItem(21L, day(DayOfWeek.MONDAY, true, false)));
    ServiceRequestModel siblingOverlaps =
        request(
            101L,
            21L,
            LocalDate.of(2027, 12, 15),
            requestItem(22L, day(DayOfWeek.TUESDAY, true, true)),
            requestItem(21L, day(DayOfWeek.MONDAY, true, true)));
    ServiceRequestModel otherLegOnly =
        request(
            102L,
            22L,
            LocalDate.of(2027, 3, 1),
            requestItem(21L, day(DayOfWeek.MONDAY, false, true)));
    ServiceRequestModel laterTerm =
        request(
            103L,
            23L,
            LocalDate.of(2027, 12, 16),
            requestItem(21L, day(DayOfWeek.MONDAY, true, true)));
    ServiceRequestModel sameLink =
        request(
            104L,
            10L,
            LocalDate.of(2027, 3, 1),
            requestItem(21L, day(DayOfWeek.MONDAY, true, true)));
    ServiceRequestModel otherDependent =
        request(
            105L,
            24L,
            LocalDate.of(2027, 3, 1),
            requestItem(22L, day(DayOfWeek.MONDAY, true, true)));

    List<ServiceRequestModel> competing =
        policy.findCompetingRequests(
            signed,
            signed.getItems(),
            List.of(
                overlapping, siblingOverlaps, otherLegOnly, laterTerm, sameLink, otherDependent));

    assertThat(competing).containsExactly(overlapping, siblingOverlaps);
  }

  @Test
  void matchesCompetingContractsOnlyWhenSlotsAndTermsOverlap() {
    ContractModel signed =
        contract(1L, 10L, START, END, contractItem(21L, DayOfWeek.MONDAY, RouteLeg.OUTBOUND));

    ContractModel overlapping =
        contract(
            2L,
            20L,
            LocalDate.of(2027, 6, 1),
            LocalDate.of(2028, 1, 31),
            contractItem(21L, DayOfWeek.MONDAY, RouteLeg.OUTBOUND));
    ContractModel touchingEnd =
        contract(
            3L,
            21L,
            END,
            LocalDate.of(2028, 6, 30),
            contractItem(22L, DayOfWeek.TUESDAY, RouteLeg.RETURN),
            contractItem(21L, DayOfWeek.MONDAY, RouteLeg.OUTBOUND));
    ContractModel nextYear =
        contract(
            4L,
            22L,
            LocalDate.of(2028, 2, 1),
            LocalDate.of(2028, 12, 15),
            contractItem(21L, DayOfWeek.MONDAY, RouteLeg.OUTBOUND));
    ContractModel otherLeg =
        contract(5L, 23L, START, END, contractItem(21L, DayOfWeek.MONDAY, RouteLeg.RETURN));
    ContractModel touchingStart =
        contract(
            6L,
            24L,
            LocalDate.of(2026, 6, 1),
            START,
            contractItem(21L, DayOfWeek.MONDAY, RouteLeg.OUTBOUND));
    ContractModel previousYear =
        contract(
            7L,
            25L,
            LocalDate.of(2026, 2, 1),
            START.minusDays(1),
            contractItem(21L, DayOfWeek.MONDAY, RouteLeg.OUTBOUND));
    ContractModel sameLinkContract =
        contract(8L, 10L, START, END, contractItem(21L, DayOfWeek.MONDAY, RouteLeg.OUTBOUND));
    ContractModel sameContract =
        contract(1L, 10L, START, END, contractItem(21L, DayOfWeek.MONDAY, RouteLeg.OUTBOUND));

    List<ContractModel> competing =
        policy.findCompetingContracts(
            signed,
            signed.getItems(),
            List.of(
                overlapping,
                touchingEnd,
                touchingStart,
                previousYear,
                nextYear,
                otherLeg,
                sameLinkContract,
                sameContract));

    assertThat(competing).containsExactly(overlapping, touchingEnd, touchingStart);
    assertThat(policy.findCompetingRequests(signed, List.of(), List.of())).isEmpty();
    assertThat(policy.findCompetingContracts(signed, List.of(), List.of(overlapping))).isEmpty();
  }

  private ContractModel contract(
      Long id, Long linkId, LocalDate startsOn, LocalDate endsOn, ContractItemModel... items) {
    ClientDriverModel link = new ClientDriverModel();
    link.setId(linkId);
    ContractModel model = new ContractModel();
    model.setId(id);
    model.setClientDriver(link);
    model.setStatus(ContractStatus.AWAITING_SIGNATURES);
    model.setStartsOn(startsOn);
    model.setEndsOn(endsOn);
    for (ContractItemModel item : items) {
      model.addItem(item);
    }
    return model;
  }

  private ContractItemModel contractItem(Long dependentId, DayOfWeek weekday, RouteLeg leg) {
    ScheduleSlotModel slot = new ScheduleSlotModel();
    slot.setWeekday(weekday);
    slot.setLeg(leg);
    slot.setShift(OperationShift.MORNING);
    slot.setPickupTime(LocalTime.of(6, 40));
    ScheduleModel schedule = new ScheduleModel();
    schedule.addSlot(slot);
    ContractItemModel item = new ContractItemModel();
    item.setDependentId(dependentId);
    item.setSchedule(schedule);
    return item;
  }

  private ServiceRequestModel request(
      Long id, Long linkId, LocalDate desiredStartDate, ServiceRequestItemModel... items) {
    ClientDriverModel link = new ClientDriverModel();
    link.setId(linkId);
    ServiceRequestModel model = new ServiceRequestModel();
    model.setId(id);
    model.setClientDriver(link);
    model.setDesiredStartDate(desiredStartDate);
    for (ServiceRequestItemModel item : items) {
      model.addItem(item);
    }
    return model;
  }

  private ServiceRequestItemModel requestItem(Long dependentId, ServiceRequestDayModel... days) {
    ServiceRequestItemModel item = new ServiceRequestItemModel();
    item.setDependentId(dependentId);
    for (ServiceRequestDayModel day : days) {
      item.addDay(day);
    }
    return item;
  }

  private ServiceRequestDayModel day(
      DayOfWeek weekday, boolean needsOutbound, boolean needsReturn) {
    ServiceRequestDayModel day = new ServiceRequestDayModel();
    day.setWeekday(weekday);
    day.setSchoolShift(SchoolShift.MORNING);
    day.setNeedsOutbound(needsOutbound);
    day.setNeedsReturn(needsReturn);
    return day;
  }
}
