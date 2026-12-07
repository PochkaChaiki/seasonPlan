--liquibase formatted sql

--changeset seasonplan:019-participation-evidence
-- Link provisioning is administrative migration/DBA work, not a self-service identity claim.
create table work_participant_accounts (
    participant_id text primary key check (length(trim(participant_id)) > 0),
    account_id uuid not null unique references users(id) on delete restrict
);
create table work_participation_confirmations (
    assignment_id uuid primary key references fairy_assignments(id) on delete restrict,
    actor_id text not null check (length(trim(actor_id)) > 0),
    confirmed_at timestamptz not null,
    provenance text not null check (provenance = 'SELF_CONFIRMATION_V1')
);
grant select on work_participant_accounts to seasonplan_runtime;
grant select, insert on work_participation_confirmations to seasonplan_runtime;
alter table audit_log_entries drop constraint audit_log_entries_action_check;
alter table audit_log_entries add constraint audit_log_entries_action_check check (
    action in ('SEASON_PLAN_CREATED','SEASON_PLAN_UPDATED','SEASON_PLAN_SUBMITTED','SEASON_PLAN_VERIFIED',
      'SEASON_PLAN_APPROVED','SEASON_PLAN_RETURNED','POLLEN_RESERVATION_CONFIRMED','POLLEN_RESERVATION_REJECTED',
      'MAGIC_TASK_CREATED','MAGIC_TASK_UPDATED','FAIRY_ASSIGNED','FAIRY_PARTICIPATION_CONFIRMED','SEASON_MARKED_RITUAL_READY',
      'RITUAL_SESSION_STARTED','RITUAL_EVENT_RECORDED','RITUAL_SESSION_FINISHED','SEASON_PLAN_ACTIVATED',
      'CLIMATE_METRIC_RECORDED','MAGIC_INCIDENT_REGISTERED','MAGIC_INCIDENT_RESOLVED','MAGIC_INCIDENT_REOPENED',
      'INCIDENT_SEVERITY_CHANGED','CORRECTION_ACTION_CREATED','CORRECTION_ACTION_CHANGED',
      'SEASON_REPORT_GENERATED','SEASON_REPORT_APPROVED','SEASON_PLAN_COMPLETED','SEASON_PLAN_ARCHIVED',
      'POLLEN_CONSUMPTION_RECORDED','SEASON_EMERGENCY_ENTERED')
);


--changeset seasonplan:019-participation-immutable splitStatements:false
create function protect_work_participation() returns trigger language plpgsql as $$
begin
    raise exception 'participation evidence is immutable';
end $$;
create trigger work_confirmation_immutable before update or delete on work_participation_confirmations
for each row execute function protect_work_participation();
create trigger work_confirmation_no_truncate before truncate on work_participation_confirmations
for each statement execute function protect_work_participation();
create trigger work_account_link_immutable before update or delete on work_participant_accounts
for each row execute function protect_work_participation();
create trigger work_account_link_no_truncate before truncate on work_participant_accounts
for each statement execute function protect_work_participation();
