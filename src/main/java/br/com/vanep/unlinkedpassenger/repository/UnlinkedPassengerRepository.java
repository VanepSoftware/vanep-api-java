package br.com.vanep.unlinkedpassenger.repository;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.driveroccupancy.dto.ShiftOccupancyDTO;
import br.com.vanep.driverstudent.dto.UnlinkedStudentRowDTO;
import br.com.vanep.routepassenger.dto.RoutePassengerDTO;
import br.com.vanep.shared.enums.OperationShift;
import br.com.vanep.unlinkedpassenger.model.UnlinkedPassengerModel;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UnlinkedPassengerRepository extends JpaRepository<UnlinkedPassengerModel, Long> {
  @Query(
      """
      select passenger from UnlinkedPassengerModel passenger
      join fetch passenger.school school
      left join fetch school.city
      join fetch passenger.address address
      join fetch address.city
      join fetch passenger.schedule schedule
      left join fetch schedule.slots
      where passenger.driver.id = :driverId
      order by passenger.name
      """)
  List<UnlinkedPassengerModel> findByDriverId(Long driverId);

  @Query(
      """
      select new br.com.vanep.driverstudent.dto.UnlinkedStudentRowDTO(
        passenger.id, passenger.token, passenger.name, school.token, school.name,
        passenger.schoolShift, passenger.vehicleId, passenger.dependentId, schedule.id)
      from UnlinkedPassengerModel passenger
      join passenger.school school
      join passenger.schedule schedule
      where passenger.driver.id = :driverId
        and (
          :vehicleId is null
          or passenger.vehicleId is null
          or passenger.vehicleId = :vehicleId
          or not exists (
            select vehicle.id from VehicleModel vehicle
            where vehicle.id = passenger.vehicleId and vehicle.active = true))
        and (
          passenger.dependentId is null
          or not exists (
            select item.id from ContractItemModel item
            join item.contract contract
            where item.dependentId = passenger.dependentId
              and contract.clientDriver.driver.id = passenger.driver.id
              and (
                (contract.status = br.com.vanep.contract.enums.ContractStatus.ACTIVE
                  and contract.startsOn <= :today
                  and contract.endsOn >= :today)
                or (contract.status = br.com.vanep.contract.enums.ContractStatus.SIGNED
                  and contract.endsOn >= :today))
              and (
                :vehicleId is null
                or contract.vehicleId is null
                or contract.vehicleId = :vehicleId
                or not exists (
                  select contractVehicle.id from VehicleModel contractVehicle
                  where contractVehicle.id = contract.vehicleId
                    and contractVehicle.active = true))))
      """)
  List<UnlinkedStudentRowDTO> findStudentsOfDriver(
      Long driverId, @Nullable Long vehicleId, LocalDate today);

  @Query(
      """
      select passenger from UnlinkedPassengerModel passenger
      join fetch passenger.address
      where passenger.driver.id = :driverId and passenger.dependentId in :dependentIds
      """)
  List<UnlinkedPassengerModel> findByDriverIdAndDependentIdIn(
      Long driverId, Collection<Long> dependentIds);

  boolean existsByDriver_IdAndDependentIdAndIdNot(Long driverId, Long dependentId, Long id);

  @Modifying(flushAutomatically = true)
  @Query(
      value =
          """
          UPDATE unlinked_passenger SET vehicle_id = NULL
          WHERE vehicle_id = :vehicleId AND deleted_at IS NULL
          """,
      nativeQuery = true)
  int clearVehicleId(@Param("vehicleId") Long vehicleId);

  @Query(
      """
      select passenger from UnlinkedPassengerModel passenger
      where passenger.driver.id = :driverId
        and passenger.school.id = :schoolId
        and passenger.dependentId is null
        and not exists (
          select match.id from FamilyMatchModel match
          where match.unlinkedPassengerId = passenger.id
            and match.status = br.com.vanep.familymatch.enums.FamilyMatchStatus.PENDING)
      """)
  List<UnlinkedPassengerModel> findUnmergedAtSchool(Long driverId, Long schoolId);

  @Query(
      """
      select passenger from UnlinkedPassengerModel passenger
      join fetch passenger.school school
      left join fetch school.city
      join fetch passenger.address address
      join fetch address.city
      join fetch passenger.schedule schedule
      left join fetch schedule.slots
      where passenger.token = :token and passenger.driver.id = :driverId
      """)
  Optional<UnlinkedPassengerModel> findByTokenAndDriverId(String token, Long driverId);

  @Query(
      """
      select new br.com.vanep.routepassenger.dto.RoutePassengerDTO(
        br.com.vanep.routepassenger.enums.PassengerSource.UNLINKED_PASSENGER,
        passenger.token, passenger.name, dependent.token, school.token, school.name,
        slot.leg, slot.pickupTime,
        address.zipCode, address.street, address.number, address.complement,
        address.neighborhood, city.token, city.name, address.googlePlaceId)
      from UnlinkedPassengerModel passenger
      join passenger.school school
      join passenger.address address
      join address.city city
      join passenger.schedule schedule
      join schedule.slots slot
      left join DependentModel dependent on dependent.id = passenger.dependentId
      where passenger.driver.id = :driverId
        and slot.weekday = :weekday and slot.shift = :shift
        and (
          passenger.dependentId is null
          or not exists (
            select item.id from ContractItemModel item
            where item.dependentId = passenger.dependentId
              and item.contract.clientDriver.driver.id = passenger.driver.id
              and item.contract.status = br.com.vanep.contract.enums.ContractStatus.ACTIVE
              and item.contract.startsOn <= :serviceDate
              and item.contract.endsOn >= :serviceDate))
      """)
  List<RoutePassengerDTO> findRoutePassengers(
      Long driverId, LocalDate serviceDate, DayOfWeek weekday, OperationShift shift);

  @Query(
      """
      select new br.com.vanep.driveroccupancy.dto.ShiftOccupancyDTO(
        slot.shift, count(distinct passenger.id))
      from UnlinkedPassengerModel passenger
      join passenger.schedule schedule
      join schedule.slots slot
      where passenger.driver.id = :driverId
        and (
          :vehicleId is null
          or passenger.vehicleId is null
          or passenger.vehicleId = :vehicleId
          or not exists (
            select vehicle.id from VehicleModel vehicle
            where vehicle.id = passenger.vehicleId and vehicle.active = true))
        and (
          passenger.dependentId is null
          or not exists (
            select item.id from ContractItemModel item
            where item.dependentId = passenger.dependentId
              and item.contract.clientDriver.driver.id = passenger.driver.id
              and item.contract.status in :statuses
              and item.contract.startsOn <= :day
              and item.contract.endsOn >= :day))
      group by slot.shift
      """)
  List<ShiftOccupancyDTO> countPassengersByShift(
      Long driverId, @Nullable Long vehicleId, LocalDate day, Collection<ContractStatus> statuses);

  @Query(
      """
      select count(passenger) from UnlinkedPassengerModel passenger
      where passenger.driver.id = :driverId
        and (
          :vehicleId is null
          or passenger.vehicleId is null
          or passenger.vehicleId = :vehicleId
          or not exists (
            select vehicle.id from VehicleModel vehicle
            where vehicle.id = passenger.vehicleId and vehicle.active = true))
        and (
          passenger.dependentId is null
          or not exists (
            select item.id from ContractItemModel item
            where item.dependentId = passenger.dependentId
              and item.contract.clientDriver.driver.id = passenger.driver.id
              and item.contract.status in :statuses
              and item.contract.startsOn <= :day
              and item.contract.endsOn >= :day))
      """)
  long countStudents(
      Long driverId, @Nullable Long vehicleId, LocalDate day, Collection<ContractStatus> statuses);

  @Query(
      """
      select count(passenger) from UnlinkedPassengerModel passenger
      where passenger.driver.id = :driverId and passenger.dependentId is not null
        and (
          :vehicleId is null
          or passenger.vehicleId is null
          or passenger.vehicleId = :vehicleId
          or not exists (
            select vehicle.id from VehicleModel vehicle
            where vehicle.id = passenger.vehicleId and vehicle.active = true))
        and not exists (
          select item.id from ContractItemModel item
          where item.dependentId = passenger.dependentId
            and item.contract.clientDriver.driver.id = passenger.driver.id
            and item.contract.status in :statuses
            and item.contract.startsOn <= :day
            and item.contract.endsOn >= :day)
      """)
  long countMergedStudents(
      Long driverId, @Nullable Long vehicleId, LocalDate day, Collection<ContractStatus> statuses);
}
