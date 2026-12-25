--liquibase formatted sql

--changeset seasonplan:053-participant-profile splitStatements:false
alter table public.work_participants
    add column profile_version uuid not null default pg_catalog.gen_random_uuid();

-- Do not grant the runtime role unrestricted deletes or updates to directory facts.
create function public.replace_linked_work_participant_profile(
    target_participant text,
    expected_version uuid,
    edit_actor uuid,
    replacement_name text,
    replacement_talents text[],
    replacement_starts timestamp[],
    replacement_ends timestamp[]
) returns boolean language plpgsql security definer
set search_path = pg_catalog, pg_temp
as $profile$
begin
    -- A frozen snapshot can miss an assignment committed before the lock was acquired.
    if pg_catalog.current_setting('transaction_isolation') <> 'read committed' then
        raise exception 'participant profile edits require read committed isolation' using errcode = '25000';
    end if;

    if coalesce(pg_catalog.cardinality(replacement_talents), 0) = 0
       or exists (select 1 from pg_catalog.unnest(replacement_talents) as item(talent)
                  where item.talent is null or pg_catalog.char_length(item.talent) > 120
                     or item.talent ~ '^[[:space:]]*$')
       or (replacement_name is null) <> (replacement_starts is null)
       or (replacement_name is null) <> (replacement_ends is null)
       or (replacement_name is not null and (
           replacement_name ~ '^[[:space:]]*$' or pg_catalog.cardinality(replacement_starts) = 0
           or pg_catalog.cardinality(replacement_starts) <> pg_catalog.cardinality(replacement_ends))) then
        raise exception 'invalid participant profile facts' using errcode = '23514';
    end if;

    -- Use the assignment lock before reading current work or changing facts.
    perform pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended('assignment:' || target_participant, 0));
    perform 1 from public.users u where u.id = edit_actor and u.enabled for share;
    if not found or not exists (
        select 1 from public.user_roles r where r.user_id = edit_actor
          and r.role = case when replacement_name is null then 'FAIRY_PARTICIPANT'
                            else 'TALENT_COORDINATOR' end
    ) then
        raise exception 'participant profile actor is not authorized' using errcode = '42501';
    end if;
    update public.work_participants p
       set display_name = coalesce(replacement_name, p.display_name),
           profile_version = pg_catalog.gen_random_uuid()
     where p.id = target_participant and p.profile_version = expected_version
       and exists (select 1 from public.work_participant_accounts l where l.participant_id = p.id
                   and (replacement_name is not null or l.account_id = edit_actor));
    if not found then
        return false;
    end if;

    delete from public.work_participant_talents t where t.participant_id = target_participant;
    insert into public.work_participant_talents(participant_id, talent)
        select target_participant, item.talent from pg_catalog.unnest(replacement_talents) as item(talent);

    if replacement_name is not null then
        delete from public.work_participant_availability w where w.participant_id = target_participant;
        insert into public.work_participant_availability(participant_id, starts_at, ends_at)
            select target_participant, fact.starts_at, fact.ends_at
            from rows from (pg_catalog.unnest(replacement_starts), pg_catalog.unnest(replacement_ends))
                as fact(starts_at, ends_at);
    end if;
    if exists (
        select 1 from public.fairy_assignments a
        join public.magic_tasks t on t.id = a.magic_task_id
        join public.season_plans p on p.id = t.season_plan_id
        where a.fairy_id = target_participant and a.status <> 'SUPERSEDED'
          and t.status not in ('COMPLETED', 'CANCELLED')
          and p.status not in ('COMPLETED', 'ARCHIVED')
          and (not exists (select 1 from public.work_participant_talents f
                           where f.participant_id = target_participant and f.talent = t.required_talent)
            or not exists (select 1 from public.work_participant_availability w
                           where w.participant_id = target_participant
                             and w.starts_at <= t.starts_at and w.ends_at >= t.ends_at))
    ) then
        raise exception 'participant profile would invalidate an assignment' using errcode = '23514';
    end if;

    insert into public.audit_log_entries(id, object_id, action, actor_id, created_at, comment)
        values (pg_catalog.gen_random_uuid(), target_participant, 'WORK_PARTICIPANT_PROFILE_UPDATED',
                edit_actor::text, pg_catalog.statement_timestamp(),
                case when replacement_name is null then 'Own participant talents updated'
                     else 'Participant profile updated' end);
    return true;
end;
$profile$;

revoke all on function public.replace_linked_work_participant_profile(
    text, uuid, uuid, text, text[], timestamp[], timestamp[]) from public;
grant execute on function public.replace_linked_work_participant_profile(
    text, uuid, uuid, text, text[], timestamp[], timestamp[]) to seasonplan_runtime;

alter table public.audit_log_entries drop constraint audit_log_entries_action_check;
alter table public.audit_log_entries add constraint audit_log_entries_action_check check (
    action in ('SEASON_PLAN_CREATED','SEASON_PLAN_UPDATED','SEASON_PLAN_SUBMITTED','SEASON_PLAN_VERIFIED',
      'SEASON_PLAN_APPROVED','SEASON_PLAN_RETURNED','POLLEN_RESERVATION_CONFIRMED','POLLEN_RESERVATION_REJECTED',
      'MAGIC_TASK_CREATED','MAGIC_TASK_UPDATED','MAGIC_TASK_EXECUTION_RECORDED','FAIRY_ASSIGNED',
      'WORK_PARTICIPANT_PROVISIONED','WORK_PARTICIPANT_PROFILE_UPDATED','FAIRY_PARTICIPATION_CONFIRMED','FAIRY_ASSIGNMENT_REPLACED','SEASON_MARKED_RITUAL_READY',
      'RITUAL_SESSION_STARTED','RITUAL_EVENT_RECORDED','RITUAL_SESSION_FINISHED','SEASON_PLAN_ACTIVATED',
      'CLIMATE_METRIC_RECORDED','MAGIC_INCIDENT_REGISTERED','MAGIC_INCIDENT_RESOLVED','MAGIC_INCIDENT_REOPENED',
      'INCIDENT_DETAILS_UPDATED','INCIDENT_SEVERITY_CHANGED','CORRECTION_ACTION_CREATED','CORRECTION_ACTION_CHANGED',
      'SEASON_REPORT_GENERATED','SEASON_REPORT_APPROVED','SEASON_PLAN_COMPLETED','SEASON_PLAN_ARCHIVED',
      'POLLEN_CONSUMPTION_RECORDED','SEASON_EMERGENCY_ENTERED','METRIC_SOURCE_IMPORTED',
      'CORRECTION_ESCALATION_EVALUATED','TASK_DEADLINE_EVALUATED',
      'SEASON_OPERATIONAL_DECISION','EMERGENCY_OPERATION_AUTHORIZED','POLLEN_DEMAND_CALCULATED','POLLEN_RESERVATION_AMENDED','POLLEN_CAPACITY_DEFICIT',
      'APPROVAL_CONDITION_SATISFIED','SEASON_CALENDAR_RENEWED','RITUAL_LAUNCH_SANCTIONED','USER_ACCOUNT_DEACTIVATED')
);
