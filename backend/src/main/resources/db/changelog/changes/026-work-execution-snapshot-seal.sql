--liquibase formatted sql

--changeset seasonplan:026-work-execution-snapshot-seal
-- Existing events are not backfilled with invented transaction evidence.
alter table work_execution_events add column recorded_transaction xid8;
alter table work_execution_events alter column recorded_transaction set default pg_current_xact_id();

--changeset seasonplan:026-work-execution-snapshot-guard splitStatements:false
create or replace function validate_work_execution_participant() returns trigger language plpgsql as $$
begin
    if not exists(select 1 from fairy_assignments a join work_execution_events e on e.task_id = a.magic_task_id
        where a.id = new.assignment_id and e.operation_id = new.operation_id and a.magic_task_id = new.task_id
        and e.recorded_transaction = pg_current_xact_id()
        and a.status = 'CONFIRMED' and a.fairy_id = new.participant_id and a.role = new.role and a.talent = new.talent
        and a.confirmed_at is not distinct from new.confirmed_at) then
        raise exception 'execution snapshot must match assignments in the original command transaction';
    end if;
    return new;
end $$;
