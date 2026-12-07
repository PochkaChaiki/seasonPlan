--liquibase formatted sql

--changeset seasonplan:027-ritual-start-operations
create table ritual_start_operations (
    operation_id uuid primary key,
    session_id uuid not null unique references ritual_sessions(id) on delete restrict,
    actor_id text not null check (length(trim(actor_id)) > 0),
    approved_revision bigint not null check (approved_revision >= 0),
    sanction_id text not null check (length(trim(sanction_id)) > 0),
    policy_version text not null check (length(trim(policy_version)) > 0 and policy_version <> 'UNAVAILABLE')
);
grant select, insert on ritual_start_operations to seasonplan_runtime;

--changeset seasonplan:027-ritual-start-guards splitStatements:false
create function validate_ritual_start_operation() returns trigger language plpgsql as $$
begin
    if not exists(select 1 from ritual_sessions r join season_plans s on s.id = r.season_plan_id
        where r.id = new.session_id and r.starter = new.actor_id and r.result is null
        and s.material_revision = new.approved_revision) then
        raise exception 'ritual start evidence must match current revision and running session';
    end if;
    return new;
end $$;
create trigger ritual_start_validate before insert on ritual_start_operations
for each row execute function validate_ritual_start_operation();
create trigger ritual_start_immutable before update or delete on ritual_start_operations
for each row execute function protect_work_participation();
create trigger ritual_start_no_truncate before truncate on ritual_start_operations
for each statement execute function protect_work_participation();
