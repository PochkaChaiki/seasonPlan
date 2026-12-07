--liquibase formatted sql

--changeset seasonplan:030-response-history
create table response_command_history (
 operation_id uuid primary key,
 season_plan_id uuid not null references season_plans(id) on delete restrict,
 kind text not null check(kind in ('REGISTER','CLASSIFY','UPDATE_DETAILS','CREATE_CORRECTION','PROGRESS','RESOLVE','REOPEN')),
 actor_id text not null check(length(trim(actor_id))>0),
 recorded_at timestamptz not null,
 policy_version text not null check(length(trim(policy_version))>0 and policy_version<>'UNAVAILABLE'),
 incident_id uuid references magic_incidents(id) on delete restrict,
 action_id uuid references correction_actions(id) on delete restrict,
 payload jsonb not null,
 check(jsonb_typeof(payload)='object'),
 check((payload->'command'->>'operationId')::uuid=operation_id),
 check((payload->'command'->>'planId')::uuid=season_plan_id),
 check(payload->'command'->>'kind'=kind),
 check(payload->>'actorId'=actor_id),
 check(payload->>'policyVersion'=policy_version),
 check((payload->>'recordedAt')::timestamptz=recorded_at)
);
create index response_command_history_plan on response_command_history(season_plan_id,recorded_at,operation_id);
grant select,insert on response_command_history to seasonplan_runtime;

alter table audit_log_entries drop constraint audit_log_entries_action_check;
alter table audit_log_entries add constraint audit_log_entries_action_check check (
    action in ('SEASON_PLAN_CREATED','SEASON_PLAN_UPDATED','SEASON_PLAN_SUBMITTED','SEASON_PLAN_VERIFIED',
      'SEASON_PLAN_APPROVED','SEASON_PLAN_RETURNED','POLLEN_RESERVATION_CONFIRMED','POLLEN_RESERVATION_REJECTED',
      'MAGIC_TASK_CREATED','MAGIC_TASK_UPDATED','MAGIC_TASK_EXECUTION_RECORDED','FAIRY_ASSIGNED','WORK_PARTICIPANT_PROVISIONED','FAIRY_PARTICIPATION_CONFIRMED','FAIRY_ASSIGNMENT_REPLACED','SEASON_MARKED_RITUAL_READY',
      'RITUAL_SESSION_STARTED','RITUAL_EVENT_RECORDED','RITUAL_SESSION_FINISHED','SEASON_PLAN_ACTIVATED',
      'CLIMATE_METRIC_RECORDED','MAGIC_INCIDENT_REGISTERED','MAGIC_INCIDENT_RESOLVED','MAGIC_INCIDENT_REOPENED',
      'INCIDENT_DETAILS_UPDATED','INCIDENT_SEVERITY_CHANGED','CORRECTION_ACTION_CREATED','CORRECTION_ACTION_CHANGED',
      'SEASON_REPORT_GENERATED','SEASON_REPORT_APPROVED','SEASON_PLAN_COMPLETED','SEASON_PLAN_ARCHIVED',
      'POLLEN_CONSUMPTION_RECORDED','SEASON_EMERGENCY_ENTERED')
);

--changeset seasonplan:030-response-history-guards splitStatements:false
create function validate_response_history() returns trigger language plpgsql as $$
begin
 if new.incident_id is not null and not exists(select 1 from magic_incidents i where i.id=new.incident_id and i.season_plan_id=new.season_plan_id) then raise exception 'response incident must belong to plan'; end if;
 if new.action_id is not null and not exists(select 1 from correction_actions a where a.id=new.action_id and a.season_plan_id=new.season_plan_id) then raise exception 'response correction must belong to plan'; end if;
 if (new.kind in ('CREATE_CORRECTION','PROGRESS') and new.action_id is null) or (new.kind not in ('CREATE_CORRECTION','PROGRESS') and new.incident_id is null) then raise exception 'response history requires actual owner result'; end if;
 if (new.payload->'incident'->>'id')::uuid is distinct from new.incident_id or (new.payload->'correction'->>'id')::uuid is distinct from new.action_id then raise exception 'response history snapshot identity mismatch'; end if;
 return new;
end $$;
create trigger response_history_validate before insert on response_command_history for each row execute function validate_response_history();
create trigger response_history_immutable before update or delete on response_command_history for each row execute function protect_work_participation();
create trigger response_history_no_truncate before truncate on response_command_history for each statement execute function protect_work_participation();
