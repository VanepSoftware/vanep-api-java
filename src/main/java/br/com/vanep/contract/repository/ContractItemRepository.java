package br.com.vanep.contract.repository;

import br.com.vanep.contract.enums.ContractStatus;
import br.com.vanep.contract.model.ContractItemModel;
import br.com.vanep.driveroccupancy.dto.ShiftOccupancyDTO;
import br.com.vanep.driverstudent.dto.ContractStudentRowDTO;
import br.com.vanep.routepassenger.dto.RoutePassengerDTO;
import br.com.vanep.schedule.model.ScheduleSlotModel;
import br.com.vanep.shared.enums.OperationShift;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ContractItemRepository extends JpaRepository<ContractItemModel, Long> {
  @Query(
      """
      select item from ContractItemModel item
      join fetch item.schedule schedule
      left join fetch schedule.slots
      where item.contract.id in :contractIds
      order by item.id
      """)
  List<ContractItemModel> findByContractIdIn(Collection<Long> contractIds);

  /**
   * Items of the client's ACTIVE contracts in force on {@code serviceDate}, with their schedule.
   */
  @Query(
      """
      select distinct item from ContractItemModel item
      join fetch item.contract contract
      join fetch contract.clientDriver clientDriver
      join fetch clientDriver.driver driver
      join fetch driver.user
      join fetch item.schedule schedule
      left join fetch schedule.slots
      where clientDriver.client.id = :clientId
        and contract.status = br.com.vanep.contract.enums.ContractStatus.ACTIVE
        and contract.startsOn <= :to and contract.endsOn >= :from
      """)
  List<ContractItemModel> findActiveOfClientBetween(Long clientId, LocalDate from, LocalDate to);

  /**
   * Same as {@link #findActiveOfClientBetween}, for dependents shared with a secondary guardian.
   */
  @Query(
      """
      select distinct item from ContractItemModel item
      join fetch item.contract contract
      join fetch contract.clientDriver clientDriver
      join fetch clientDriver.driver driver
      join fetch driver.user
      join fetch item.schedule schedule
      left join fetch schedule.slots
      where item.dependentId in :dependentIds
        and contract.status = br.com.vanep.contract.enums.ContractStatus.ACTIVE
        and contract.startsOn <= :to and contract.endsOn >= :from
      """)
  List<ContractItemModel> findActiveOfDependentsBetween(
      Collection<Long> dependentIds, LocalDate from, LocalDate to);

  @Query(
      """
      select slot from ScheduleSlotModel slot
      join fetch slot.schedule schedule
      where schedule.id in (
        select item.schedule.id from ContractItemModel item
        where item.dependentId = :dependentId and item.contract.status in :statuses)
      """)
  List<ScheduleSlotModel> findSlotsByDependentIdAndContractStatusIn(
      Long dependentId, Collection<ContractStatus> statuses);

  @Query(
      """
      select new br.com.vanep.routepassenger.dto.RoutePassengerDTO(
        br.com.vanep.routepassenger.enums.PassengerSource.CONTRACT_ITEM,
        item.token, dependent.name, dependent.token, school.token, school.name,
        slot.leg, slot.pickupTime,
        item.pickupZipCode, item.pickupStreet, item.pickupNumber, item.pickupComplement,
        item.pickupNeighborhood, city.token, city.name, item.pickupGooglePlaceId)
      from ContractItemModel item
      join item.contract contract
      join DependentModel dependent on dependent.id = item.dependentId
      join SchoolModel school on school.id = item.schoolId
      join CityModel city on city.id = item.pickupCityId
      join item.schedule schedule
      join schedule.slots slot
      where contract.clientDriver.driver.id = :driverId
        and contract.status = br.com.vanep.contract.enums.ContractStatus.ACTIVE
        and contract.startsOn <= :serviceDate and contract.endsOn >= :serviceDate
        and slot.weekday = :weekday and slot.shift = :shift
      """)
  List<RoutePassengerDTO> findRoutePassengers(
      Long driverId, LocalDate serviceDate, DayOfWeek weekday, OperationShift shift);

  @Query(
      """
      select new br.com.vanep.driveroccupancy.dto.ShiftOccupancyDTO(
        slot.shift, count(distinct item.dependentId))
      from ContractItemModel item
      join item.contract contract
      join item.schedule schedule
      join schedule.slots slot
      where contract.clientDriver.driver.id = :driverId
        and contract.status = br.com.vanep.contract.enums.ContractStatus.ACTIVE
        and contract.startsOn <= :today and contract.endsOn >= :today
        and (
          :vehicleId is null
          or contract.vehicleId is null
          or contract.vehicleId = :vehicleId
          or not exists (
            select vehicle.id from VehicleModel vehicle
            where vehicle.id = contract.vehicleId and vehicle.active = true))
      group by slot.shift
      """)
  List<ShiftOccupancyDTO> countActivePassengersByShift(
      Long driverId, @Nullable Long vehicleId, LocalDate today);

  @Query(
      """
      select count(distinct item.dependentId)
      from ContractItemModel item
      join item.contract contract
      where contract.clientDriver.driver.id = :driverId
        and contract.status = br.com.vanep.contract.enums.ContractStatus.ACTIVE
        and contract.startsOn <= :today and contract.endsOn >= :today
        and (
          :vehicleId is null
          or contract.vehicleId is null
          or contract.vehicleId = :vehicleId
          or not exists (
            select vehicle.id from VehicleModel vehicle
            where vehicle.id = contract.vehicleId and vehicle.active = true))
      """)
  long countActiveDependents(Long driverId, @Nullable Long vehicleId, LocalDate today);

  @Query(
      """
      select count(item) from ContractItemModel item
      where item.dependentId = :dependentId
        and item.contract.clientDriver.driver.id = :driverId
        and item.contract.status = br.com.vanep.contract.enums.ContractStatus.ACTIVE
      """)
  long countActiveForDriverAndDependent(Long driverId, Long dependentId);

  @Query(
      """
      select new br.com.vanep.driverstudent.dto.ContractStudentRowDTO(
        item.token, dependent.name, dependent.token, school.token, school.name, schedule.id,
        contract.vehicleId)
      from ContractItemModel item
      join item.contract contract
      join DependentModel dependent on dependent.id = item.dependentId
      join SchoolModel school on school.id = item.schoolId
      join item.schedule schedule
      where contract.clientDriver.driver.id = :driverId
        and contract.status = br.com.vanep.contract.enums.ContractStatus.ACTIVE
        and contract.startsOn <= :today and contract.endsOn >= :today
        and (
          :vehicleId is null
          or contract.vehicleId is null
          or contract.vehicleId = :vehicleId
          or not exists (
            select vehicle.id from VehicleModel vehicle
            where vehicle.id = contract.vehicleId and vehicle.active = true))
      """)
  List<ContractStudentRowDTO> findActiveStudentsOfDriver(
      Long driverId, @Nullable Long vehicleId, LocalDate today);

  @Modifying
  @Query(
      value =
          """
          UPDATE contract_item SET deleted_at = NULL
          WHERE contract_id = (SELECT id FROM contract WHERE token = :token)
          """,
      nativeQuery = true)
  int restoreByContractToken(@Param("token") String token);

  @Modifying
  @Query(
      value =
          """
          UPDATE schedule SET deleted_at = NULL
          WHERE id IN (
            SELECT item.schedule_id FROM contract_item item
            JOIN contract ON contract.id = item.contract_id
            WHERE contract.token = :token)
          """,
      nativeQuery = true)
  int restoreSchedulesByContractToken(@Param("token") String token);

  // Contract schedules are immutable, so every slot of an item's schedule went away with
  // the contract and comes back with it.
  @Modifying
  @Query(
      value =
          """
          UPDATE schedule_slot SET deleted_at = NULL
          WHERE schedule_id IN (
            SELECT item.schedule_id FROM contract_item item
            JOIN contract ON contract.id = item.contract_id
            WHERE contract.token = :token)
          """,
      nativeQuery = true)
  int restoreSlotsByContractToken(@Param("token") String token);
}
