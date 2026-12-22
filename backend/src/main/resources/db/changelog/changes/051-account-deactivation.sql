--liquibase formatted sql

--changeset seasonplan:051-account-deactivation-audit
alter table audit_log_entries drop constraint audit_log_entries_action_check;
alter table audit_log_entries add constraint audit_log_entries_action_check check (
    action in ('SEASON_PLAN_CREATED','SEASON_PLAN_UPDATED','SEASON_PLAN_SUBMITTED','SEASON_PLAN_VERIFIED',
      'SEASON_PLAN_APPROVED','SEASON_PLAN_RETURNED','POLLEN_RESERVATION_CONFIRMED','POLLEN_RESERVATION_REJECTED',
      'MAGIC_TASK_CREATED','MAGIC_TASK_UPDATED','MAGIC_TASK_EXECUTION_RECORDED','FAIRY_ASSIGNED',
      'WORK_PARTICIPANT_PROVISIONED','FAIRY_PARTICIPATION_CONFIRMED','FAIRY_ASSIGNMENT_REPLACED','SEASON_MARKED_RITUAL_READY',
      'RITUAL_SESSION_STARTED','RITUAL_EVENT_RECORDED','RITUAL_SESSION_FINISHED','SEASON_PLAN_ACTIVATED',
      'CLIMATE_METRIC_RECORDED','MAGIC_INCIDENT_REGISTERED','MAGIC_INCIDENT_RESOLVED','MAGIC_INCIDENT_REOPENED',
      'INCIDENT_DETAILS_UPDATED','INCIDENT_SEVERITY_CHANGED','CORRECTION_ACTION_CREATED','CORRECTION_ACTION_CHANGED',
      'SEASON_REPORT_GENERATED','SEASON_REPORT_APPROVED','SEASON_PLAN_COMPLETED','SEASON_PLAN_ARCHIVED',
      'POLLEN_CONSUMPTION_RECORDED','SEASON_EMERGENCY_ENTERED','METRIC_SOURCE_IMPORTED',
      'CORRECTION_ESCALATION_EVALUATED','TASK_DEADLINE_EVALUATED',
      'SEASON_OPERATIONAL_DECISION','EMERGENCY_OPERATION_AUTHORIZED','POLLEN_DEMAND_CALCULATED','POLLEN_RESERVATION_AMENDED','POLLEN_CAPACITY_DEFICIT',
      'APPROVAL_CONDITION_SATISFIED','SEASON_CALENDAR_RENEWED','RITUAL_LAUNCH_SANCTIONED','USER_ACCOUNT_DEACTIVATED')
);

create index correction_actions_open_owner_idx on correction_actions(assigned_to)
where status in ('OPEN', 'IN_PROGRESS');

--changeset seasonplan:051-account-deactivation-guards splitStatements:false
create function participant_has_unresolved_assignments(target_participant text)
returns boolean language sql stable as $$
    select exists (
        select 1 from fairy_assignments assignment
        join magic_tasks task on task.id = assignment.magic_task_id
        where assignment.fairy_id = target_participant and assignment.status <> 'SUPERSEDED'
          and task.status not in ('COMPLETED', 'CANCELLED')
    );
$$;

-- The account command locks the user FOR UPDATE before calling this function. New linked
-- work holds a conflicting FOR SHARE lock until its own transaction completes.
create function account_deactivation_blocker(target_account uuid) returns text language sql as $$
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
    end;
$$;

create function require_assignable_account(target_account uuid) returns void language plpgsql as $$
declare account_enabled boolean;
begin
    select enabled into account_enabled from users where id = target_account for share;
    if account_enabled is false then
        raise exception 'linked account is disabled' using errcode = '23514';
    end if;
end;
$$;

create function check_assignment_account() returns trigger language plpgsql as $$
declare linked_account uuid;
begin
    if new.status <> 'SUPERSEDED' and (tg_op = 'INSERT' or new.fairy_id is distinct from old.fairy_id) then
        -- Match the participant lock used by assignment commands. A new link cannot race
        -- an assignment that would otherwise find no linked account to lock.
        perform pg_advisory_xact_lock(hashtextextended('assignment:' || new.fairy_id, 0));
        select account_id into linked_account from work_participant_accounts where participant_id = new.fairy_id;
        perform require_assignable_account(linked_account);
    end if;
    return new;
end;
$$;
create trigger assignment_account_enabled before insert or update of fairy_id on fairy_assignments
for each row execute function check_assignment_account();

create function check_work_participant_link_account() returns trigger language plpgsql as $$
begin
    perform pg_advisory_xact_lock(hashtextextended('assignment:' || new.participant_id, 0));
    -- Only a link that attaches existing work could strand it. Linking policy is separate.
    if participant_has_unresolved_assignments(new.participant_id) then
        perform require_assignable_account(new.account_id);
    end if;
    return new;
end;
$$;
create trigger work_participant_link_account_enabled before insert on work_participant_accounts
for each row execute function check_work_participant_link_account();

create function check_correction_account() returns trigger language plpgsql as $$
begin
    -- Preserve the exact actor identifier contract. Do not interpret owner labels or aliases.
    if new.status in ('OPEN', 'IN_PROGRESS')
       and new.assigned_to ~ '^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$' then
        perform require_assignable_account(new.assigned_to::uuid);
    end if;
    return new;
end;
$$;
create trigger correction_account_enabled before insert or update of assigned_to, status on correction_actions
for each row execute function check_correction_account();
