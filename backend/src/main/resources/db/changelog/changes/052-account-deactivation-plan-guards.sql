--liquibase formatted sql

--changeset seasonplan:052-account-deactivation-plan-guards splitStatements:false
create index season_plans_reviewable_creator_idx on season_plans(created_by)
where status in ('DRAFT', 'SUBMITTED', 'VERIFIED');

create or replace function participant_has_unresolved_assignments(target_participant text)
returns boolean language sql stable as $$
    select exists (
        select 1 from fairy_assignments assignment
        join magic_tasks task on task.id = assignment.magic_task_id
        join season_plans plan on plan.id = task.season_plan_id
        where assignment.fairy_id = target_participant and assignment.status <> 'SUPERSEDED'
          and task.status not in ('COMPLETED', 'CANCELLED')
          and plan.status not in ('COMPLETED', 'ARCHIVED')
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
              and plan.status in ('DRAFT', 'SUBMITTED', 'VERIFIED')
        ) then 'PLANS'
    end;
$$;

create function check_reviewable_plan_creator_account() returns trigger language plpgsql as $$
declare account_enabled boolean;
begin
    if new.status in ('DRAFT', 'SUBMITTED', 'VERIFIED')
       and new.created_by ~ '^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$'
       and (tg_op = 'INSERT' or new.created_by is distinct from old.created_by
            or old.status not in ('DRAFT', 'SUBMITTED', 'VERIFIED')) then
        -- Serialize new reviewable ownership with the deactivation command's FOR UPDATE lock.
        select enabled into account_enabled from users where id = new.created_by::uuid for share;
        if account_enabled is false then
            raise exception 'season plan creator account is disabled' using errcode = '23514';
        end if;
    end if;
    return new;
end;
$$;

create trigger reviewable_plan_creator_account_enabled
before insert or update of created_by, status on season_plans
for each row execute function check_reviewable_plan_creator_account();
