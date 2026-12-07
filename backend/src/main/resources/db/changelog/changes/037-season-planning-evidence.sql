--liquibase formatted sql

--changeset seasonplan:037-season-planning-evidence
create table season_planning_acceptance (
    season_plan_id uuid not null,
    material_revision bigint not null,
    edit_version uuid primary key,
    stage text not null check (stage in ('SAVED', 'SUBMITTED', 'VERIFIED', 'APPROVED')),
    calendar_receipt_id uuid unique references calendar_validation_evidence(id),
    conflict_policy_version text not null check (length(trim(conflict_policy_version)) > 0),
    schedule_provenance text not null check (length(trim(schedule_provenance)) > 0),
    actor_id text not null check (length(trim(actor_id)) > 0),
    accepted_at timestamptz not null,
    foreign key (season_plan_id, material_revision) references season_plan_material_revisions(season_plan_id, material_revision)
);
create unique index season_planning_approved_material on season_planning_acceptance(season_plan_id, material_revision) where stage = 'APPROVED';
create table season_readiness_evidence (
    season_plan_id uuid not null,
    material_revision bigint not null,
    edit_version uuid primary key,
    actor_id text not null check (length(trim(actor_id)) > 0),
    recorded_at timestamptz not null,
    calendar_receipt_id uuid references season_planning_acceptance(calendar_receipt_id),
    payload jsonb not null,
    foreign key (season_plan_id, material_revision) references season_plan_material_revisions(season_plan_id, material_revision),
    check (((payload->>'planId')::uuid = season_plan_id and (payload->>'materialRevision')::bigint = material_revision
       and (payload->>'editVersion')::uuid = edit_version and payload->>'actorId' = actor_id
       and (payload#>>'{assessment,calendarReceiptId}')::uuid is not distinct from calendar_receipt_id
       and payload#>'{assessment,blockers}' = '[]'::jsonb) is true)
);
revoke all on season_planning_acceptance, season_readiness_evidence from public, seasonplan_runtime;
grant select, insert on season_planning_acceptance, season_readiness_evidence to seasonplan_runtime;
create trigger season_planning_acceptance_no_change before update or delete on season_planning_acceptance
    for each row execute function prevent_material_revision_mutation();
create trigger season_planning_acceptance_no_truncate before truncate on season_planning_acceptance
    for each statement execute function prevent_material_revision_mutation();
create trigger season_readiness_evidence_no_change before update or delete on season_readiness_evidence
    for each row execute function prevent_material_revision_mutation();
create trigger season_readiness_evidence_no_truncate before truncate on season_readiness_evidence
    for each statement execute function prevent_material_revision_mutation();

--changeset seasonplan:037-season-planning-evidence-guards splitStatements:false
create function guard_season_planning_evidence() returns trigger language plpgsql as $$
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
              and a.stage = 'APPROVED' and a.calendar_receipt_id is distinct from new.calendar_receipt_id) then
        raise exception 'readiness must reference the approval calendar receipt' using errcode = '23514';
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
                 and a.material_revision = new.material_revision and a.stage = 'APPROVED' and a.calendar_receipt_id = new.calendar_receipt_id)
                 or new.recorded_at < (provider->>'validFrom')::timestamptz or new.recorded_at >= (provider->>'validUntil')::timestamptz then
                raise exception 'readiness requires current approval calendar evidence' using errcode = '23514';
            end if;
        end if;
    end if;
    return new;
end;
$$;

--changeset seasonplan:037-season-planning-evidence-triggers
create trigger season_planning_acceptance_guard before insert on season_planning_acceptance
    for each row execute function guard_season_planning_evidence();
create trigger season_readiness_evidence_guard before insert on season_readiness_evidence
    for each row execute function guard_season_planning_evidence();
