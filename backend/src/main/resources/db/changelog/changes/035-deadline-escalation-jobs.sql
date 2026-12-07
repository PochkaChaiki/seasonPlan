--liquibase formatted sql
--changeset seasonplan:035-deadline-escalation-jobs
create table correction_escalation_jobs (
 subject_id uuid primary key references correction_actions(id) on delete restrict,
 season_plan_id uuid not null references season_plans(id) on delete restrict,
 next_run timestamptz not null,
 finished boolean not null default false,
 claim_token uuid, lease_until timestamptz,
 attempts bigint not null default 0 check(attempts>=0),
 last_error text check(last_error is null or last_error='POLICY_OR_DELIVERY_UNAVAILABLE'),
 unique(subject_id,season_plan_id),
 check((claim_token is null)=(lease_until is null))
);
create index correction_escalation_due on correction_escalation_jobs(next_run,subject_id) where not finished;
create table correction_escalation_receipts (
 claim_token uuid primary key,
 subject_id uuid not null,
 season_plan_id uuid not null,
 receipt text not null check(length(trim(receipt))>0),
 recorded_at timestamptz not null,
 foreign key(subject_id,season_plan_id) references correction_escalation_jobs(subject_id,season_plan_id) on delete restrict
);
grant select,insert on correction_escalation_jobs,correction_escalation_receipts to seasonplan_runtime;
grant update(next_run,finished,claim_token,lease_until,attempts,last_error) on correction_escalation_jobs to seasonplan_runtime;
create trigger correction_escalation_receipt_immutable before update or delete on correction_escalation_receipts for each row execute function protect_work_participation();
create trigger correction_escalation_receipt_no_truncate before truncate on correction_escalation_receipts for each statement execute function protect_work_participation();
create table task_deadline_jobs (
 subject_id uuid primary key references magic_tasks(id) on delete restrict,
 season_plan_id uuid not null references season_plans(id) on delete restrict,
 next_run timestamptz not null,
 finished boolean not null default false,
 claim_token uuid, lease_until timestamptz,
 attempts bigint not null default 0 check(attempts>=0),
 last_error text check(last_error is null or last_error='POLICY_OR_DELIVERY_UNAVAILABLE'),
 unique(subject_id,season_plan_id),
 check((claim_token is null)=(lease_until is null))
);
create index task_deadline_due on task_deadline_jobs(next_run,subject_id) where not finished;
create table task_deadline_receipts (
 claim_token uuid primary key,
 subject_id uuid not null,
 season_plan_id uuid not null,
 receipt text not null check(length(trim(receipt))>0),
 recorded_at timestamptz not null,
 foreign key(subject_id,season_plan_id) references task_deadline_jobs(subject_id,season_plan_id) on delete restrict
);
grant select,insert on task_deadline_jobs,task_deadline_receipts to seasonplan_runtime;
grant update(next_run,finished,claim_token,lease_until,attempts,last_error) on task_deadline_jobs to seasonplan_runtime;
create trigger task_deadline_receipt_immutable before update or delete on task_deadline_receipts for each row execute function protect_work_participation();
create trigger task_deadline_receipt_no_truncate before truncate on task_deadline_receipts for each statement execute function protect_work_participation();
alter table audit_log_entries drop constraint audit_log_entries_action_check;
alter table audit_log_entries add constraint audit_log_entries_action_check check (
    action in ('SEASON_PLAN_CREATED','SEASON_PLAN_UPDATED','SEASON_PLAN_SUBMITTED','SEASON_PLAN_VERIFIED',
      'SEASON_PLAN_APPROVED','SEASON_PLAN_RETURNED','POLLEN_RESERVATION_CONFIRMED','POLLEN_RESERVATION_REJECTED',
      'MAGIC_TASK_CREATED','MAGIC_TASK_UPDATED','MAGIC_TASK_EXECUTION_RECORDED','FAIRY_ASSIGNED','WORK_PARTICIPANT_PROVISIONED','FAIRY_PARTICIPATION_CONFIRMED','FAIRY_ASSIGNMENT_REPLACED','SEASON_MARKED_RITUAL_READY',
      'RITUAL_SESSION_STARTED','RITUAL_EVENT_RECORDED','RITUAL_SESSION_FINISHED','SEASON_PLAN_ACTIVATED',
      'CLIMATE_METRIC_RECORDED','MAGIC_INCIDENT_REGISTERED','MAGIC_INCIDENT_RESOLVED','MAGIC_INCIDENT_REOPENED',
      'INCIDENT_DETAILS_UPDATED','INCIDENT_SEVERITY_CHANGED','CORRECTION_ACTION_CREATED','CORRECTION_ACTION_CHANGED',
      'SEASON_REPORT_GENERATED','SEASON_REPORT_APPROVED','SEASON_PLAN_COMPLETED','SEASON_PLAN_ARCHIVED',
      'POLLEN_CONSUMPTION_RECORDED','SEASON_EMERGENCY_ENTERED','METRIC_SOURCE_IMPORTED','CORRECTION_ESCALATION_EVALUATED','TASK_DEADLINE_EVALUATED')
);



--changeset seasonplan:035-correction_escalation-guards splitStatements:false
create function validate_correction_escalation_job() returns trigger language plpgsql as $$
begin
 if tg_op='DELETE' or tg_op='TRUNCATE' then raise exception 'deadline jobs cannot be deleted or truncated'; end if;
 if tg_op='UPDATE' and (new.subject_id,new.season_plan_id) is distinct from (old.subject_id,old.season_plan_id) then raise exception 'deadline job identity immutable'; end if;
 if not exists(select 1 from correction_actions s where s.id=new.subject_id and s.season_plan_id=new.season_plan_id) then raise exception 'deadline job scope mismatch'; end if;
 return new;
end $$;
create trigger correction_escalation_job_scope before insert or update or delete on correction_escalation_jobs for each row execute function validate_correction_escalation_job();
create trigger correction_escalation_job_no_truncate before truncate on correction_escalation_jobs for each statement execute function validate_correction_escalation_job();
create function validate_correction_escalation_receipt() returns trigger language plpgsql as $$
begin
 if not exists(select 1 from correction_escalation_jobs j where j.subject_id=new.subject_id and j.season_plan_id=new.season_plan_id and j.claim_token=new.claim_token and j.lease_until>new.recorded_at) then raise exception 'receipt requires current claim'; end if;
 return new;
end $$;
create trigger correction_escalation_receipt_claim before insert on correction_escalation_receipts for each row execute function validate_correction_escalation_receipt();

--changeset seasonplan:035-task_deadline-guards splitStatements:false
create function validate_task_deadline_job() returns trigger language plpgsql as $$
begin
 if tg_op='DELETE' or tg_op='TRUNCATE' then raise exception 'deadline jobs cannot be deleted or truncated'; end if;
 if tg_op='UPDATE' and (new.subject_id,new.season_plan_id) is distinct from (old.subject_id,old.season_plan_id) then raise exception 'deadline job identity immutable'; end if;
 if not exists(select 1 from magic_tasks s where s.id=new.subject_id and s.season_plan_id=new.season_plan_id) then raise exception 'deadline job scope mismatch'; end if;
 return new;
end $$;
create trigger task_deadline_job_scope before insert or update or delete on task_deadline_jobs for each row execute function validate_task_deadline_job();
create trigger task_deadline_job_no_truncate before truncate on task_deadline_jobs for each statement execute function validate_task_deadline_job();
create function validate_task_deadline_receipt() returns trigger language plpgsql as $$
begin
 if not exists(select 1 from task_deadline_jobs j where j.subject_id=new.subject_id and j.season_plan_id=new.season_plan_id and j.claim_token=new.claim_token and j.lease_until>new.recorded_at) then raise exception 'receipt requires current claim'; end if;
 return new;
end $$;
create trigger task_deadline_receipt_claim before insert on task_deadline_receipts for each row execute function validate_task_deadline_receipt();
