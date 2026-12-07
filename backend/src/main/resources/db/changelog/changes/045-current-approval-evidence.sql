--liquibase formatted sql

--changeset seasonplan:045-current-approval-evidence
create table season_condition_evidence (
    approval_id uuid not null references season_planning_acceptance(edit_version),
    condition_key text not null,
    evidence_reference text not null check (length(trim(evidence_reference)) between 1 and 512),
    policy_version text not null check (length(trim(policy_version)) > 0),
    actor_id uuid not null,
    recorded_at timestamptz not null,
    primary key (approval_id, condition_key)
);
create table season_calendar_renewals (
    approval_id uuid not null references season_planning_acceptance(edit_version),
    previous_receipt_id uuid not null unique references calendar_validation_evidence(id),
    receipt_id uuid primary key references calendar_validation_evidence(id),
    policy_version text not null check (length(trim(policy_version)) > 0),
    actor_id uuid not null,
    recorded_at timestamptz not null,
    check (previous_receipt_id <> receipt_id)
);
create index season_calendar_renewals_approval on season_calendar_renewals(approval_id);
create table season_launch_sanctions (
    id uuid primary key,
    approval_id uuid not null references season_planning_acceptance(edit_version),
    decision_order bigint generated always as identity,
    actor_id uuid not null,
    recorded_at timestamptz not null
);
create unique index season_launch_sanctions_order on season_launch_sanctions(approval_id, decision_order desc);
alter table ritual_start_operations add column chief_sanction_id uuid unique references season_launch_sanctions(id);
alter table season_readiness_evidence drop constraint season_readiness_evidence_calendar_receipt_id_fkey;
alter table season_readiness_evidence add foreign key (calendar_receipt_id) references calendar_validation_evidence(id);
grant select, insert on season_condition_evidence, season_calendar_renewals, season_launch_sanctions to seasonplan_runtime;
create trigger season_condition_evidence_immutable before update or delete on season_condition_evidence
    for each row execute function prevent_material_revision_mutation();
create trigger season_condition_evidence_no_truncate before truncate on season_condition_evidence
    for each statement execute function prevent_material_revision_mutation();
create trigger season_calendar_renewals_immutable before update or delete on season_calendar_renewals
    for each row execute function prevent_material_revision_mutation();
create trigger season_calendar_renewals_no_truncate before truncate on season_calendar_renewals
    for each statement execute function prevent_material_revision_mutation();
create trigger season_launch_sanctions_immutable before update or delete on season_launch_sanctions
    for each row execute function prevent_material_revision_mutation();
create trigger season_launch_sanctions_no_truncate before truncate on season_launch_sanctions
    for each statement execute function prevent_material_revision_mutation();

--changeset seasonplan:045-approval-evidence-guards splitStatements:false
create function season_current_calendar_receipt(approval uuid) returns uuid language sql stable as $$
    select coalesce((select c.receipt_id from season_calendar_renewals c where c.approval_id = approval and not exists
        (select 1 from season_calendar_renewals next where next.previous_receipt_id = c.receipt_id)), a.calendar_receipt_id)
    from season_planning_acceptance a where a.edit_version = approval;
$$;

create function guard_current_approval_evidence() returns trigger language plpgsql as $$
declare
    approved season_planning_acceptance%rowtype;
    current_conditions jsonb;
    role_name text := 'CHIEF_GUARDIAN';
    original_resource jsonb;
    replacement_resource jsonb;
begin
    select a.* into approved from season_planning_acceptance a join season_plans p on p.id = a.season_plan_id
      where a.edit_version = new.approval_id and a.stage = 'APPROVED' and p.material_revision = a.material_revision
        and p.status in ('APPROVED','RITUAL_READY');
    if not found or new.recorded_at < approved.accepted_at then
        raise exception 'decision requires current approval evidence' using errcode = '23514';
    end if;
    if tg_table_name = 'season_condition_evidence' then
        select approval_conditions into current_conditions from season_plans where id = approved.season_plan_id;
        select item->>'ownerRole' into role_name from jsonb_array_elements(current_conditions) item where item->>'key' = new.condition_key;
    end if;
    if not exists(select 1 from users u join user_roles r on r.user_id = u.id
        where u.id = new.actor_id and u.enabled and r.role = role_name) then
        raise exception 'approval evidence requires authorized active actor' using errcode = '23514';
    end if;
    if tg_table_name = 'season_calendar_renewals' then
        select payload->'evidence' into original_resource from calendar_validation_evidence where id = new.previous_receipt_id;
        select payload->'evidence' into replacement_resource from calendar_validation_evidence where id = new.receipt_id;
        if new.previous_receipt_id is distinct from season_current_calendar_receipt(new.approval_id)
            or original_resource->'request' is distinct from replacement_resource->'request'
            or replacement_resource->'findings' is distinct from '[]'::jsonb
            or (replacement_resource->>'issuedAt')::timestamptz <= (original_resource->>'issuedAt')::timestamptz
            or new.recorded_at < (replacement_resource->>'validFrom')::timestamptz
            or new.recorded_at >= (replacement_resource->>'validUntil')::timestamptz
            or (replacement_resource->>'validUntil')::timestamptz <= (original_resource->>'validUntil')::timestamptz
            or exists(select 1 from season_planning_acceptance where calendar_receipt_id = new.receipt_id) then
            raise exception 'renewal requires newer scoped provider evidence linked to the current approval' using errcode = '23514';
        end if;
    end if;
    return new;
end;
$$;

create trigger season_condition_evidence_guard before insert on season_condition_evidence
    for each row execute function guard_current_approval_evidence();
create trigger season_calendar_renewal_guard before insert on season_calendar_renewals
    for each row execute function guard_current_approval_evidence();
create trigger season_launch_sanction_guard before insert on season_launch_sanctions
    for each row execute function guard_current_approval_evidence();

create function guard_ritual_chief_sanction() returns trigger language plpgsql as $$
begin
    if new.chief_sanction_id is not null and not exists(
        select 1 from ritual_sessions r join season_plans p on p.id = r.season_plan_id
            join season_planning_acceptance a on a.season_plan_id = p.id and a.material_revision = p.material_revision and a.stage = 'APPROVED'
            join season_launch_sanctions s on s.approval_id = a.edit_version
        where r.id = new.session_id and s.id = new.chief_sanction_id and new.approved_revision = a.material_revision
          and p.status = 'RITUAL_READY' and s.recorded_at <= r.started_at
          and not exists(select 1 from season_launch_sanctions latest where latest.approval_id = a.edit_version and latest.decision_order > s.decision_order)
    ) then
        raise exception 'launch must use current Chief Keeper sanction' using errcode = '23514';
    end if;
    return new;
end;
$$;
create trigger ritual_start_chief_sanction_guard before insert on ritual_start_operations
    for each row execute function guard_ritual_chief_sanction();

--changeset seasonplan:045-renewed-readiness-guard splitStatements:false
create or replace function guard_season_planning_evidence() returns trigger language plpgsql as $$
declare
    required_state text;
    provider jsonb;
    material jsonb;
begin
    if tg_table_name = 'season_planning_acceptance' then
        required_state := case new.stage when 'SAVED' then 'DRAFT' else new.stage end;
    else
        required_state := 'RITUAL_READY';
    end if;
    if not exists(select 1 from season_plans p where p.id = new.season_plan_id and p.edit_version = new.edit_version
        and p.material_revision = new.material_revision and p.status = required_state and p.updated_by = new.actor_id
        and p.xmin::text::bigint = mod(txid_current(), 4294967296)) then
        raise exception 'planning evidence must match a plan written in this transaction' using errcode = '23514';
    end if;
    if tg_table_name = 'season_readiness_evidence' and exists(select 1 from season_planning_acceptance a
            where a.season_plan_id = new.season_plan_id and a.material_revision = new.material_revision
              and a.stage = 'APPROVED' and season_current_calendar_receipt(a.edit_version) is distinct from new.calendar_receipt_id) then
        raise exception 'readiness must reference the approval calendar receipt' using errcode = '23514';
    end if;
    if tg_table_name = 'season_readiness_evidence' and exists(
        select 1 from season_plans p cross join lateral jsonb_array_elements(p.approval_conditions) item
        where p.id = new.season_plan_id and not exists(
            select 1 from season_condition_evidence c join season_planning_acceptance a on a.edit_version = c.approval_id
            where a.season_plan_id = p.id and a.material_revision = p.material_revision and a.stage = 'APPROVED'
                and c.condition_key = item->>'key')
    ) then
        raise exception 'readiness requires validated approval conditions' using errcode = '23514';
    end if;
    if new.calendar_receipt_id is not null then
        select payload->'evidence' into provider from calendar_validation_evidence where id = new.calendar_receipt_id;
        select snapshot->'material' into material from season_plan_material_revisions
            where season_plan_id = new.season_plan_id and material_revision = new.material_revision;
        if provider is null or ((provider->'request') - 'schedule'::text) is distinct from (material - 'schedule'::text)
            or coalesce(provider->'request'->'schedule', 'null'::jsonb) is distinct from coalesce(material->'schedule', 'null'::jsonb)
            or provider->'findings' is distinct from '[]'::jsonb then
            raise exception 'calendar scope must match accepted material' using errcode = '23514';
        end if;
        if tg_table_name = 'season_planning_acceptance' then
            if new.accepted_at < (provider->>'validFrom')::timestamptz or new.accepted_at >= (provider->>'validUntil')::timestamptz then
                raise exception 'calendar receipt must be valid at acceptance' using errcode = '23514';
            end if;
        else
            if not exists(select 1 from season_planning_acceptance a where a.season_plan_id = new.season_plan_id
                 and a.material_revision = new.material_revision and a.stage = 'APPROVED' and season_current_calendar_receipt(a.edit_version) = new.calendar_receipt_id)
                 or new.recorded_at < (provider->>'validFrom')::timestamptz or new.recorded_at >= (provider->>'validUntil')::timestamptz then
                raise exception 'readiness requires current approval calendar evidence' using errcode = '23514';
            end if;
        end if;
    end if;
    return new;
end;
$$;

--changeset seasonplan:045-approval-evidence-audit-actions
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
      'APPROVAL_CONDITION_SATISFIED','SEASON_CALENDAR_RENEWED','RITUAL_LAUNCH_SANCTIONED')
);
