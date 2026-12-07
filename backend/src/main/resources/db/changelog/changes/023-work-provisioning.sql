--liquibase formatted sql

--changeset seasonplan:023-work-provisioning
create table work_participant_provisions (
    participant_id text primary key references work_participants(id) on delete restrict,
    account_id uuid references users(id) on delete restrict,
    actor_id text not null check (length(trim(actor_id)) > 0),
    provisioned_at timestamptz not null,
    policy_version text not null check (length(trim(policy_version)) > 0 and policy_version <> 'UNAVAILABLE')
);
grant insert on work_participants, work_participant_talents, work_participant_availability, work_participant_accounts to seasonplan_runtime;
grant select, insert on work_participant_provisions to seasonplan_runtime;
alter table audit_log_entries drop constraint audit_log_entries_action_check;
alter table audit_log_entries add constraint audit_log_entries_action_check check (
    action in ('SEASON_PLAN_CREATED','SEASON_PLAN_UPDATED','SEASON_PLAN_SUBMITTED','SEASON_PLAN_VERIFIED',
      'SEASON_PLAN_APPROVED','SEASON_PLAN_RETURNED','POLLEN_RESERVATION_CONFIRMED','POLLEN_RESERVATION_REJECTED',
      'MAGIC_TASK_CREATED','MAGIC_TASK_UPDATED','MAGIC_TASK_EXECUTION_RECORDED','FAIRY_ASSIGNED','WORK_PARTICIPANT_PROVISIONED','FAIRY_PARTICIPATION_CONFIRMED','FAIRY_ASSIGNMENT_REPLACED','SEASON_MARKED_RITUAL_READY',
      'RITUAL_SESSION_STARTED','RITUAL_EVENT_RECORDED','RITUAL_SESSION_FINISHED','SEASON_PLAN_ACTIVATED',
      'CLIMATE_METRIC_RECORDED','MAGIC_INCIDENT_REGISTERED','MAGIC_INCIDENT_RESOLVED','MAGIC_INCIDENT_REOPENED',
      'INCIDENT_SEVERITY_CHANGED','CORRECTION_ACTION_CREATED','CORRECTION_ACTION_CHANGED',
      'SEASON_REPORT_GENERATED','SEASON_REPORT_APPROVED','SEASON_PLAN_COMPLETED','SEASON_PLAN_ARCHIVED',
      'POLLEN_CONSUMPTION_RECORDED','SEASON_EMERGENCY_ENTERED')
);





--changeset seasonplan:023-work-provisioning-immutable splitStatements:false
create trigger work_provision_immutable before update or delete on work_participant_provisions
for each row execute function protect_work_participation();
create trigger work_provision_no_truncate before truncate on work_participant_provisions
for each statement execute function protect_work_participation();
