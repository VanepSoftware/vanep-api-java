-- The old requests carry free text, which does not fit the suggestion of each field.
delete from proposal_adjustment;

alter table proposal_adjustment
    drop constraint proposal_adjustment_content_check,
    drop column suggested_value,
    add column suggestion jsonb,
    add constraint proposal_adjustment_content_check
        check (case when field = 'OTHER' then suggestion is null and note is not null
                    else suggestion is not null and suggestion ? 'type'
                         and suggestion ->> 'type' = field end);

comment on column proposal_adjustment.suggestion is
    'What the client suggests, in the shape of the field ("type" repeats it). Null only for OTHER, which is explained in the note.';
