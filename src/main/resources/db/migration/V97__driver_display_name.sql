alter table driver
    add column display_name varchar(255);

update driver
set display_name = users.name
from users
where users.id = driver.user_id;

alter table driver
    alter column display_name set not null;

comment on column driver.display_name is
    'Name families see in the app, such as the name of the van; users.name stays the legal name.';
