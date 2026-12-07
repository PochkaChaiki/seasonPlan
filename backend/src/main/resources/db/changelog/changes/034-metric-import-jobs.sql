--liquibase formatted sql
--changeset seasonplan:034-metric-import-jobs
create table metric_import_jobs (
 id uuid primary key,
 season_plan_id uuid not null references season_plans(id) on delete restrict,
 source text not null check(length(trim(source)) between 1 and 128),
 cursor text not null default '' check(length(cursor)<=512),
 poll_seconds integer not null check(poll_seconds between 60 and 300),
 batch_limit integer not null check(batch_limit between 1 and 500),
 next_run timestamptz not null,
 claim_token uuid,
 lease_until timestamptz,
 attempts bigint not null default 0 check(attempts>=0),
 policy_version text,
 last_error text check(last_error is null or last_error='SOURCE_IMPORT_UNAVAILABLE'),
 unique(season_plan_id,source),
 check((claim_token is null)=(lease_until is null)),
 check(policy_version is null or length(trim(policy_version))>0)
);
create index metric_import_due on metric_import_jobs(next_run,id);
grant select,insert on metric_import_jobs to seasonplan_runtime;
grant update(cursor,next_run,claim_token,lease_until,attempts,policy_version,last_error) on metric_import_jobs to seasonplan_runtime;
alter table audit_log_entries drop constraint audit_log_entries_action_check;
alter table audit_log_entries add constraint audit_log_entries_action_check check (
    action in ('SEASON_PLAN_CREATED','SEASON_PLAN_UPDATED','SEASON_PLAN_SUBMITTED','SEASON_PLAN_VERIFIED',
      'SEASON_PLAN_APPROVED','SEASON_PLAN_RETURNED','POLLEN_RESERVATION_CONFIRMED','POLLEN_RESERVATION_REJECTED',
      'MAGIC_TASK_CREATED','MAGIC_TASK_UPDATED','MAGIC_TASK_EXECUTION_RECORDED','FAIRY_ASSIGNED','WORK_PARTICIPANT_PROVISIONED','FAIRY_PARTICIPATION_CONFIRMED','FAIRY_ASSIGNMENT_REPLACED','SEASON_MARKED_RITUAL_READY',
      'RITUAL_SESSION_STARTED','RITUAL_EVENT_RECORDED','RITUAL_SESSION_FINISHED','SEASON_PLAN_ACTIVATED',
      'CLIMATE_METRIC_RECORDED','MAGIC_INCIDENT_REGISTERED','MAGIC_INCIDENT_RESOLVED','MAGIC_INCIDENT_REOPENED',
      'INCIDENT_DETAILS_UPDATED','INCIDENT_SEVERITY_CHANGED','CORRECTION_ACTION_CREATED','CORRECTION_ACTION_CHANGED',
      'SEASON_REPORT_GENERATED','SEASON_REPORT_APPROVED','SEASON_PLAN_COMPLETED','SEASON_PLAN_ARCHIVED',
      'POLLEN_CONSUMPTION_RECORDED','SEASON_EMERGENCY_ENTERED','METRIC_SOURCE_IMPORTED')
);


--changeset seasonplan:034-metric-job-identity splitStatements:false
create function protect_metric_job_identity() returns trigger language plpgsql as $$
begin
 if tg_op<>'UPDATE' then raise exception 'source jobs cannot be deleted or truncated'; end if;
 if (new.id,new.season_plan_id,new.source,new.poll_seconds,new.batch_limit) is distinct from (old.id,old.season_plan_id,old.source,old.poll_seconds,old.batch_limit) then raise exception 'source job identity immutable'; end if;
 return new;
end $$;
create trigger metric_job_identity before update or delete on metric_import_jobs for each row execute function protect_metric_job_identity();
create trigger metric_job_no_truncate before truncate on metric_import_jobs for each statement execute function protect_metric_job_identity();
