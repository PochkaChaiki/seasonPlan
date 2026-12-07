--liquibase formatted sql

--changeset seasonplan:025-work-execution-participants
-- Capture only facts actually observed by new execution commands. Do not backfill legacy work.
create table work_execution_participants (
    operation_id uuid not null references work_execution_events(operation_id) on delete restrict,
    assignment_id uuid not null references fairy_assignments(id) on delete restrict,
    task_id uuid not null references magic_tasks(id) on delete restrict,
    participant_id text not null,
    role text not null,
    talent text not null,
    confirmed_at timestamptz,
    primary key(operation_id, assignment_id)
);
grant select, insert on work_execution_participants to seasonplan_runtime;

--changeset seasonplan:025-work-execution-participant-guards splitStatements:false
create function validate_work_execution_participant() returns trigger language plpgsql as $$
begin
    if not exists(select 1 from fairy_assignments a join work_execution_events e on e.task_id = a.magic_task_id
        where a.id = new.assignment_id and e.operation_id = new.operation_id and a.magic_task_id = new.task_id
        and a.status = 'CONFIRMED' and a.fairy_id = new.participant_id and a.role = new.role and a.talent = new.talent
        and a.confirmed_at is not distinct from new.confirmed_at) then
        raise exception 'execution participant snapshot does not match current assignment';
    end if;
    return new;
end $$;
create trigger work_execution_participant_validate before insert on work_execution_participants
for each row execute function validate_work_execution_participant();
create trigger work_execution_participant_immutable before update or delete on work_execution_participants
for each row execute function protect_work_participation();
create trigger work_execution_participant_no_truncate before truncate on work_execution_participants
for each statement execute function protect_work_participation();
