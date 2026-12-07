-- VAN-127: every student of a driver rides in one of the driver's vans.

-- A van removed before deleting it was refused: its students and contracts in progress lose it.
-- Ended and cancelled contracts keep it as history.
update unlinked_passenger
set vehicle_id = null
where deleted_at is null
  and vehicle_id in (select id from vehicle where deleted_at is not null);

update contract
set vehicle_id = null
where deleted_at is null
  and status in ('AWAITING_SIGNATURES', 'SIGNED', 'ACTIVE', 'SUSPENDED')
  and vehicle_id in (select id from vehicle where deleted_at is not null);

-- A driver with a single van: whoever has no van rides in it. With several vans the driver
-- chooses in the app.
update unlinked_passenger passenger
set vehicle_id = single.vehicle_id
from (select driver_id, min(id) as vehicle_id
      from vehicle
      where deleted_at is null and is_active
      group by driver_id
      having count(*) = 1) single
where passenger.driver_id = single.driver_id
  and passenger.vehicle_id is null
  and passenger.deleted_at is null;

update contract
set vehicle_id = single.vehicle_id
from client_driver link,
     (select driver_id, min(id) as vehicle_id
      from vehicle
      where deleted_at is null and is_active
      group by driver_id
      having count(*) = 1) single
where link.id = contract.client_driver_id
  and single.driver_id = link.driver_id
  and contract.vehicle_id is null
  and contract.deleted_at is null
  and contract.status in ('AWAITING_SIGNATURES', 'SIGNED', 'ACTIVE', 'SUSPENDED');

comment on column contract.vehicle_id is
    'The van that provides the service: the one offered in the accepted proposal. Null only for a contract created by an admin before V87 whose driver has several vans, until the driver chooses one; its students count in every van meanwhile.';
