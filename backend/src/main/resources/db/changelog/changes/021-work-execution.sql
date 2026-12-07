--liquibase formatted sql

--changeset seasonplan:021-work-execution
create table work_execution_events (
    operation_id uuid primary key,
    task_id uuid not null references magic_tasks(id) on delete restrict,
    kind text not null check (kind in ('START','RESULT','COMPLETE')),
    result text,
    actor_id text not null check (length(trim(actor_id)) > 0),
    recorded_at timestamptz not null,
    provenance text not null check (provenance = 'AUTHENTICATED_COMMAND_V1'),
    policy_version text not null check (length(trim(policy_version)) > 0 and policy_version <> 'UNAVAILABLE'),
    check (kind <> 'RESULT' or length(trim(result)) > 0 and result is not null)
);
create unique index work_execution_once on work_execution_events(task_id, kind) where kind in ('START','COMPLETE');
create index work_execution_history on work_execution_events(task_id, recorded_at, operation_id);
grant select, insert on work_execution_events to seasonplan_runtime;
alter table audit_log_entries drop constraint audit_log_entries_action_check;
alter table audit_log_entries add constraint audit_log_entries_action_check check (
    action in ('SEASON_PLAN_CREATED','SEASON_PLAN_UPDATED','SEASON_PLAN_SUBMITTED','SEASON_PLAN_VERIFIED',
      'SEASON_PLAN_APPROVED','SEASON_PLAN_RETURNED','POLLEN_RESERVATION_CONFIRMED','POLLEN_RESERVATION_REJECTED',
      'MAGIC_TASK_CREATED','MAGIC_TASK_UPDATED','MAGIC_TASK_EXECUTION_RECORDED','FAIRY_ASSIGNED','FAIRY_PARTICIPATION_CONFIRMED','FAIRY_ASSIGNMENT_REPLACED','SEASON_MARKED_RITUAL_READY',
      'RITUAL_SESSION_STARTED','RITUAL_EVENT_RECORDED','RITUAL_SESSION_FINISHED','SEASON_PLAN_ACTIVATED',
      'CLIMATE_METRIC_RECORDED','MAGIC_INCIDENT_REGISTERED','MAGIC_INCIDENT_RESOLVED','MAGIC_INCIDENT_REOPENED',
      'INCIDENT_SEVERITY_CHANGED','CORRECTION_ACTION_CREATED','CORRECTION_ACTION_CHANGED',
      'SEASON_REPORT_GENERATED','SEASON_REPORT_APPROVED','SEASON_PLAN_COMPLETED','SEASON_PLAN_ARCHIVED',
      'POLLEN_CONSUMPTION_RECORDED','SEASON_EMERGENCY_ENTERED')
);




--changeset seasonplan:021-work-execution-immutable splitStatements:false
create trigger work_execution_immutable before update or delete on work_execution_events
for each row execute function protect_work_participation();
create trigger work_execution_no_truncate before truncate on work_execution_events
for each statement execute function protect_work_participation();
