-- Tests run without Flyway and no JPA model owns this table, so it mirrors V98 and V99 here. Every Spring
-- test needs it: the Togglz test listener reads all the flags before each test method.
create table if not exists feature_flag (
    feature_name varchar(100) primary key,
    feature_enabled integer not null default 0,
    strategy_id varchar(200),
    strategy_params text,
    constraint feature_flag_strategy_check
        check (strategy_id is null or strategy_id in ('gradual', 'username'))
);
