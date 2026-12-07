--liquibase formatted sql

--changeset seasonplan:020-work-directory-replacement
create table work_participants (
    id text primary key check (length(trim(id)) > 0),
    display_name text not null check (length(trim(display_name)) > 0)
);
create table work_participant_talents (
    participant_id text not null references work_participants(id) on delete restrict,
    talent text not null check (length(trim(talent)) > 0),
    primary key(participant_id, talent)
);
create table work_participant_availability (
    participant_id text not null references work_participants(id) on delete restrict,
    starts_at timestamp not null,
    ends_at timestamp not null check (ends_at > starts_at),
    primary key(participant_id, starts_at, ends_at)
);
-- Provisioned facts are read-only to the running application.
grant select on work_participants, work_participant_talents, work_participant_availability to seasonplan_runtime;
alter table fairy_assignments drop constraint fairy_assignments_status_check;
alter table fairy_assignments add constraint fairy_assignments_status_check check (status in ('PROPOSED','CONFIRMED','SUPERSEDED'));
alter table fairy_assignments drop constraint fairy_assignments_unique_role;
create unique index fairy_assignments_current_role on fairy_assignments(magic_task_id, fairy_id, role) where status <> 'SUPERSEDED';
create table work_assignment_replacements (
    operation_id uuid primary key,
    task_id uuid not null references magic_tasks(id) on delete restrict,
    old_assignment_id uuid not null unique references fairy_assignments(id) on delete restrict,
    new_assignment_id uuid not null unique references fairy_assignments(id) on delete restrict,
    participant_id text not null references work_participants(id) on delete restrict,
    actor_id text not null check (length(trim(actor_id)) > 0),
    replaced_at timestamptz not null,
    policy_version text not null check (length(trim(policy_version)) > 0 and policy_version <> 'UNAVAILABLE'),
    check (old_assignment_id <> new_assignment_id)
);
grant select, insert on work_assignment_replacements to seasonplan_runtime;
alter table audit_log_entries drop constraint audit_log_entries_action_check;
alter table audit_log_entries add constraint audit_log_entries_action_check check (
    action in ('SEASON_PLAN_CREATED','SEASON_PLAN_UPDATED','SEASON_PLAN_SUBMITTED','SEASON_PLAN_VERIFIED',
      'SEASON_PLAN_APPROVED','SEASON_PLAN_RETURNED','POLLEN_RESERVATION_CONFIRMED','POLLEN_RESERVATION_REJECTED',
      'MAGIC_TASK_CREATED','MAGIC_TASK_UPDATED','FAIRY_ASSIGNED','FAIRY_PARTICIPATION_CONFIRMED','FAIRY_ASSIGNMENT_REPLACED','SEASON_MARKED_RITUAL_READY',
      'RITUAL_SESSION_STARTED','RITUAL_EVENT_RECORDED','RITUAL_SESSION_FINISHED','SEASON_PLAN_ACTIVATED',
      'CLIMATE_METRIC_RECORDED','MAGIC_INCIDENT_REGISTERED','MAGIC_INCIDENT_RESOLVED','MAGIC_INCIDENT_REOPENED',
      'INCIDENT_SEVERITY_CHANGED','CORRECTION_ACTION_CREATED','CORRECTION_ACTION_CHANGED',
      'SEASON_REPORT_GENERATED','SEASON_REPORT_APPROVED','SEASON_PLAN_COMPLETED','SEASON_PLAN_ARCHIVED',
      'POLLEN_CONSUMPTION_RECORDED','SEASON_EMERGENCY_ENTERED')
);



--changeset seasonplan:020-work-replacement-guard splitStatements:false
create function validate_work_replacement() returns trigger language plpgsql as $$
begin
    if not exists(select 1 from fairy_assignments old_a join fairy_assignments new_a on new_a.magic_task_id = old_a.magic_task_id
        where old_a.id = new.old_assignment_id and new_a.id = new.new_assignment_id
        and old_a.magic_task_id = new.task_id and old_a.status = 'SUPERSEDED'
        and new_a.status = 'PROPOSED' and new_a.confirmed_at is null
        and new_a.fairy_id = new.participant_id and old_a.role = new_a.role) then
        raise exception 'invalid assignment replacement evidence';
    end if;
    return new;
end $$;
create trigger work_replacement_validate before insert on work_assignment_replacements
for each row execute function validate_work_replacement();
create trigger work_replacement_immutable before update or delete on work_assignment_replacements
for each row execute function protect_work_participation();
create trigger work_replacement_no_truncate before truncate on work_assignment_replacements
for each statement execute function protect_work_participation();
create function protect_assignment_confirmation() returns trigger language plpgsql as $$
begin
    if new.magic_task_id is distinct from old.magic_task_id
       or (old.confirmed_at is not null and new.confirmed_at is distinct from old.confirmed_at)
       or (old.status = 'SUPERSEDED' and new is distinct from old) then
        raise exception 'assignment history is immutable';
    end if;
    return new;
end $$;
create trigger assignment_confirmation_immutable before update on fairy_assignments
for each row execute function protect_assignment_confirmation();
