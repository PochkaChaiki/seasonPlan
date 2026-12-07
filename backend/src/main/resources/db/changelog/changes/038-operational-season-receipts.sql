--liquibase formatted sql

--changeset seasonplan:038-operational-season-receipts
create table season_operational_receipts (
    operation_id uuid primary key,
    season_plan_id uuid not null,
    material_revision bigint not null,
    kind text not null check (kind in ('ENTER_CORRECTION','STABILIZE','RESUME','RECOVER_TO_ACTIVE','RECOVER_TO_CORRECTION','CANCEL')),
    actor_id uuid not null,
    recorded_at timestamptz not null,
    resulting_version uuid not null,
    result_status text not null,
    stabilization_id uuid,
    evidence jsonb not null,
    foreign key (season_plan_id, material_revision) references season_plan_material_revisions(season_plan_id, material_revision),
    unique (season_plan_id, operation_id),
    foreign key (season_plan_id, stabilization_id) references season_operational_receipts(season_plan_id, operation_id),
    check ((kind in ('RESUME','RECOVER_TO_ACTIVE','RECOVER_TO_CORRECTION')) = (stabilization_id is not null)),
    check (((evidence#>>'{command,operationId}')::uuid = operation_id
        and (evidence#>>'{command,planId}')::uuid = season_plan_id
        and (evidence#>>'{command,stabilizationId}')::uuid is not distinct from stabilization_id
        and evidence#>>'{command,kind}' = kind and length(trim(evidence#>>'{command,reason}')) > 0
        and (evidence->>'materialRevision')::bigint = material_revision
        and (evidence->>'actorId')::uuid = actor_id and (evidence->>'recordedAt')::timestamptz = recorded_at
        and (evidence->>'resultingVersion')::uuid = resulting_version and evidence->>'after' = result_status
        and evidence#>'{decision,allowed}' = 'true'::jsonb
        and length(trim(evidence#>>'{decision,policyVersion}')) > 0
        and length(trim(evidence#>>'{decision,rationale}')) > 0) is true)
);
revoke all on season_operational_receipts from public, seasonplan_runtime;
grant select, insert on season_operational_receipts to seasonplan_runtime;
create trigger season_operational_receipts_no_change before update or delete on season_operational_receipts
for each row execute function prevent_material_revision_mutation();
create trigger season_operational_receipts_no_truncate before truncate on season_operational_receipts
for each statement execute function prevent_material_revision_mutation();

--changeset seasonplan:038-operational-season-receipt-guard splitStatements:false
create function guard_season_operational_receipt() returns trigger language plpgsql as $$
declare prior_status text := new.evidence->>'before';
declare prior_version uuid := (new.evidence#>>'{command,editVersion}')::uuid;
begin
    if not coalesce((case new.kind
        when 'ENTER_CORRECTION' then prior_status = 'ACTIVE' and new.result_status = 'CORRECTION'
        when 'STABILIZE' then prior_status in ('CORRECTION','EMERGENCY') and new.result_status = prior_status
        when 'RESUME' then prior_status = 'CORRECTION' and new.result_status = 'ACTIVE'
        when 'RECOVER_TO_ACTIVE' then prior_status = 'EMERGENCY' and new.result_status = 'ACTIVE'
        when 'RECOVER_TO_CORRECTION' then prior_status = 'EMERGENCY' and new.result_status = 'CORRECTION'
        when 'CANCEL' then prior_status in ('DRAFT','SUBMITTED','VERIFIED','APPROVED','RITUAL_READY','ACTIVE','CORRECTION','EMERGENCY')
            and new.result_status = 'CANCELLED' and new.evidence#>'{evidence,resourceClearance,clear}' = 'true'::jsonb
        end), false) or prior_version is null
        or (new.kind = 'STABILIZE') <> (prior_version = new.resulting_version)
        or not exists (select 1 from season_plans p where p.id = new.season_plan_id
            and p.edit_version = new.resulting_version and p.material_revision = new.material_revision and p.status = new.result_status
            and (new.kind = 'STABILIZE' or (p.updated_by = new.actor_id::text and p.xmin::text::bigint = mod(txid_current(), 4294967296)))) then
        raise exception 'operational receipt must match its allowed season decision' using errcode = '23514';
    end if;
    if new.stabilization_id is not null and not exists (select 1 from season_operational_receipts r
        where r.operation_id = new.stabilization_id and r.season_plan_id = new.season_plan_id
          and r.kind = 'STABILIZE' and r.resulting_version = prior_version and r.result_status = prior_status
          and r.material_revision = new.material_revision and r.evidence->'evidence' = new.evidence->'evidence') then
        raise exception 'operational receipt requires matching stabilization evidence' using errcode = '23514';
    end if;
    return new;
end;
$$;

--changeset seasonplan:038-operational-season-receipt-trigger
create trigger season_operational_receipt_guard before insert on season_operational_receipts
for each row execute function guard_season_operational_receipt();
