alter table contract_item add column snapshot jsonb;

update contract_item item
set snapshot = jsonb_build_object(
        'version', 1,
        'dependent', jsonb_build_object('name', dependent.name, 'birthDate', dependent.birth_date),
        'school', jsonb_build_object('name', school.name),
        'pickup', jsonb_build_object('cityName', city.name, 'stateUf', state.uf))
from dependent, school, city, state
where dependent.id = item.dependent_id
  and school.id = item.school_id
  and city.id = item.pickup_city_id
  and state.id = city.state_id;

alter table contract_item alter column snapshot set not null;

alter table contract_item add constraint contract_item_snapshot_check
    check (snapshot ?& array['version', 'dependent', 'school', 'pickup']);

comment on column contract_item.snapshot is
    'What was contracted, as it was when the item was created: dependent name and birth date, school name, pickup city and state. Written once and shown as is, so editing, removing or restoring the dependent, the school or the city never changes nor hides the item. The exact pickup address is in the pickup_* columns.';
comment on column contract_item.dependent_id is
    'dependent_id, school_id and pickup_city_id are taken when the item is created and never change: they are for the route, the occupancy, the slot conflict and navigation, never for display.';

alter table contract add column vehicle_id bigint references vehicle (id);

create index contract_vehicle_idx on contract (vehicle_id) where vehicle_id is not null;

comment on column contract.vehicle_id is
    'The van that provides the service: the one offered in the accepted proposal. Null for a contract created by an admin, whose students count as students without a van.';
