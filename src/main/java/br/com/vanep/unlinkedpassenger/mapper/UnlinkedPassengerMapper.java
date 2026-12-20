package br.com.vanep.unlinkedpassenger.mapper;

import br.com.vanep.address.dto.AddressResponseDTO;
import br.com.vanep.address.mapper.AddressMapper;
import br.com.vanep.schedule.mapper.ScheduleMapper;
import br.com.vanep.unlinkedpassenger.dto.UnlinkedPassengerFamilyDTO;
import br.com.vanep.unlinkedpassenger.dto.UnlinkedPassengerResponseDTO;
import br.com.vanep.unlinkedpassenger.model.UnlinkedPassengerModel;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

@Component
public class UnlinkedPassengerMapper {

  private final AddressMapper addressMapper;
  private final ScheduleMapper scheduleMapper;

  public UnlinkedPassengerMapper(AddressMapper addressMapper, ScheduleMapper scheduleMapper) {
    this.addressMapper = addressMapper;
    this.scheduleMapper = scheduleMapper;
  }

  public UnlinkedPassengerResponseDTO toResponse(
      UnlinkedPassengerModel passenger,
      UnlinkedPassengerFamilyDTO family,
      @Nullable AddressResponseDTO schoolAddress) {
    return new UnlinkedPassengerResponseDTO(
        passenger.getToken(),
        passenger.getName(),
        passenger.getSchool().getToken(),
        passenger.getSchool().getName(),
        schoolAddress,
        passenger.getSchoolShift(),
        addressMapper.toResponse(passenger.getAddress()),
        passenger.getNotes(),
        scheduleMapper.toSlotResponses(passenger.getSchedule()),
        family.vehicleToken(),
        family.dependentToken(),
        family.invitedAt(),
        family.familyMatch(),
        passenger.getCreatedAt(),
        passenger.getUpdatedAt());
  }
}
