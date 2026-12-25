--liquibase formatted sql

--changeset seasonplan:054-draft-tombstone
alter table season_plans add column deleted_at timestamptz;
alter table season_plans add constraint season_plans_only_draft_tombstones
    check (deleted_at is null or status = 'DRAFT');
revoke delete on season_plans from seasonplan_runtime;

create view operational_season_plan_ids as
    select id from season_plans where deleted_at is null;
grant select on operational_season_plan_ids to seasonplan_runtime;

drop index season_plans_reviewable_creator_idx;
create index season_plans_reviewable_creator_idx on season_plans(created_by)
where deleted_at is null and status in ('DRAFT', 'SUBMITTED', 'VERIFIED');

--changeset seasonplan:054-draft-deletion-dependencies splitStatements:false
create function season_draft_deletion_blocker(target_plan uuid)
returns text language sql stable as $$
    select case
        when exists (
            select 1 from pollen_operations o where o.season_plan_id = target_plan
              and o.state not in ('APPLIED', 'OBSOLETE', 'DENIED')
        ) or exists (
            select 1 from pollen_consumption_operations o where o.season_plan_id = target_plan
              and o.state not in ('APPLIED', 'DENIED')
        ) then 'POLLEN_PENDING'
        when exists (
            select 1 from pollen_operations o where o.season_plan_id = target_plan
              and o.state in ('APPLIED', 'OBSOLETE')
              and (o.receipt ->> 'seasonPlanId' is distinct from target_plan::text
                   or o.receipt ->> 'id' is null
                   or coalesce(o.receipt ->> 'status', '') not in ('PENDING','CONFIRMED','REJECTED'))
        ) then 'EVIDENCE_UNAVAILABLE'
        when exists (
            select 1 from pollen_reservations legacy where legacy.season_plan_id = target_plan
              and legacy.status in ('PENDING', 'CONFIRMED')
        ) or exists (
            select 1 from pollen_operations o where o.season_plan_id = target_plan
              and o.state in ('APPLIED', 'OBSOLETE')
              and o.receipt ->> 'status' in ('PENDING', 'CONFIRMED')
              and not exists (
                select 1 from pollen_operations replacement
                where replacement.season_plan_id = target_plan
                  and replacement.state in ('APPLIED', 'OBSOLETE')
                  and replacement.payload ->> 'kind' = 'AMEND'
                  and replacement.payload #>> '{amendment,mode}' = 'ATOMIC_PENDING_REPLACEMENT'
                  and replacement.payload ->> 'reservationId' = o.receipt ->> 'id'
                  and replacement.receipt ->> 'id' <> o.receipt ->> 'id'
                  and replacement.receipt ->> 'status' in ('PENDING', 'CONFIRMED')
              ) and not (
                o.receipt ->> 'status' = 'PENDING' and exists (
                    select 1 from pollen_operations rejection
                    where rejection.season_plan_id = target_plan
                      and rejection.state in ('APPLIED', 'OBSOLETE')
                      and rejection.payload ->> 'kind' = 'REJECT'
                      and rejection.receipt ->> 'id' = o.receipt ->> 'id'
                      and rejection.receipt ->> 'status' = 'REJECTED'
                )
              )
        ) then 'POLLEN_ACTIVE'
        when exists (
            select 1 from magic_tasks task where task.season_plan_id = target_plan
              and task.status not in ('COMPLETED', 'CANCELLED')
        ) or exists (
            select 1 from ritual_sessions ritual where ritual.season_plan_id = target_plan
              and ritual.completed_at is null
        ) or exists (
            select 1 from magic_incidents incident where incident.season_plan_id = target_plan
              and incident.status in ('OPEN', 'IN_PROGRESS')
        ) or exists (
            select 1 from correction_actions action
            join magic_incidents incident on incident.id = action.magic_incident_id
            where incident.season_plan_id = target_plan and action.status in ('OPEN', 'IN_PROGRESS')
        ) or exists (
            select 1 from season_report_versions draft
            where draft.season_plan_id = target_plan and draft.status = 'DRAFT'
              and not exists (select 1 from season_report_versions newer
                  where newer.season_plan_id = target_plan and newer.status = 'APPROVED'
                    and newer.version >= draft.version)
        ) then 'DEPENDENCIES_ACTIVE'
    end;
$$;

--changeset seasonplan:054-draft-deletion-guard splitStatements:false
create function protect_season_draft_tombstone() returns trigger language plpgsql as $$
begin
    if tg_op = 'INSERT' then
        if new.deleted_at is not null then
            raise exception 'cannot insert an already deleted plan' using errcode = '23514';
        end if;
        return new;
    end if;
    if old.deleted_at is not null then
        raise exception 'deleted draft evidence is immutable' using errcode = '23514';
    end if;
    if new.deleted_at is not null and (
        old.status <> 'DRAFT' or new.edit_version = old.edit_version
        or (to_jsonb(new) - array['deleted_at', 'edit_version'])
            is distinct from (to_jsonb(old) - array['deleted_at', 'edit_version'])
        or season_draft_deletion_blocker(old.id) is not null
        or not exists (
            select 1 from audit_log_entries a where a.season_plan_id = old.id
              and a.object_id = old.id::text and a.actor_id = old.created_by
              and a.action = 'SEASON_PLAN_DELETED'
              and a.xmin::text::bigint = mod(txid_current(), 4294967296)
        )
    ) then
        raise exception 'draft tombstone requires unchanged evidence and same-transaction audit'
            using errcode = '23514';
    end if;
    return new;
end;
$$;

create trigger season_draft_tombstone_guard before insert or update on season_plans
for each row execute function protect_season_draft_tombstone();

--changeset seasonplan:054-deleted-plan-deactivation-guards splitStatements:false
create or replace function participant_has_unresolved_assignments(target_participant text)
returns boolean language sql stable as $$
    select exists (
        select 1 from fairy_assignments assignment
        join magic_tasks task on task.id = assignment.magic_task_id
        join season_plans plan on plan.id = task.season_plan_id
        where assignment.fairy_id = target_participant and assignment.status <> 'SUPERSEDED'
          and task.status not in ('COMPLETED', 'CANCELLED')
          and plan.deleted_at is null and plan.status not in ('COMPLETED', 'ARCHIVED')
    );
$$;

create or replace function account_deactivation_blocker(target_account uuid)
returns text language sql as $$
    select case
        when exists (
            select 1 from work_participant_accounts link
            where link.account_id = target_account
              and participant_has_unresolved_assignments(link.participant_id)
        ) then 'ASSIGNMENTS'
        when exists (
            select 1 from correction_actions action
            where action.assigned_to = target_account::text and action.status in ('OPEN', 'IN_PROGRESS')
        ) then 'CORRECTIONS'
        when exists (
            select 1 from season_plans plan
            where plan.created_by = target_account::text
              and plan.deleted_at is null and plan.status in ('DRAFT', 'SUBMITTED', 'VERIFIED')
        ) then 'PLANS'
    end;
$$;

--changeset seasonplan:054-draft-deletion-audit
alter table audit_log_entries drop constraint audit_log_entries_action_check;
alter table audit_log_entries add constraint audit_log_entries_action_check check (
    action in ('SEASON_PLAN_CREATED','SEASON_PLAN_UPDATED','SEASON_PLAN_SUBMITTED','SEASON_PLAN_VERIFIED',
      'SEASON_PLAN_APPROVED','SEASON_PLAN_RETURNED','POLLEN_RESERVATION_CONFIRMED','POLLEN_RESERVATION_REJECTED',
      'MAGIC_TASK_CREATED','MAGIC_TASK_UPDATED','MAGIC_TASK_EXECUTION_RECORDED','FAIRY_ASSIGNED',
      'WORK_PARTICIPANT_PROVISIONED','WORK_PARTICIPANT_PROFILE_UPDATED','FAIRY_PARTICIPATION_CONFIRMED','FAIRY_ASSIGNMENT_REPLACED',
      'SEASON_MARKED_RITUAL_READY',
      'RITUAL_SESSION_STARTED','RITUAL_EVENT_RECORDED','RITUAL_SESSION_FINISHED','SEASON_PLAN_ACTIVATED',
      'CLIMATE_METRIC_RECORDED','MAGIC_INCIDENT_REGISTERED','MAGIC_INCIDENT_RESOLVED','MAGIC_INCIDENT_REOPENED',
      'INCIDENT_DETAILS_UPDATED','INCIDENT_SEVERITY_CHANGED','CORRECTION_ACTION_CREATED','CORRECTION_ACTION_CHANGED',
      'SEASON_REPORT_GENERATED','SEASON_REPORT_APPROVED','SEASON_PLAN_COMPLETED','SEASON_PLAN_ARCHIVED',
      'POLLEN_CONSUMPTION_RECORDED','SEASON_EMERGENCY_ENTERED','METRIC_SOURCE_IMPORTED',
      'CORRECTION_ESCALATION_EVALUATED','TASK_DEADLINE_EVALUATED',
      'SEASON_OPERATIONAL_DECISION','EMERGENCY_OPERATION_AUTHORIZED','POLLEN_DEMAND_CALCULATED','POLLEN_RESERVATION_AMENDED','POLLEN_CAPACITY_DEFICIT',
      'APPROVAL_CONDITION_SATISFIED','SEASON_CALENDAR_RENEWED','RITUAL_LAUNCH_SANCTIONED','USER_ACCOUNT_DEACTIVATED',
      'SEASON_PLAN_DELETED')
);
