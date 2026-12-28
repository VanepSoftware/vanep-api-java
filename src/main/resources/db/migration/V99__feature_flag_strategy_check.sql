-- Togglz keeps a flag off, without any error or log, when it does not know the strategy.
alter table feature_flag
    add constraint feature_flag_strategy_check
        check (strategy_id is null or strategy_id in ('gradual', 'username'));
