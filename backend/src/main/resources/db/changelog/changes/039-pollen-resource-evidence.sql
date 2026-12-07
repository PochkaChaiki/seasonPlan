--liquibase formatted sql

--changeset seasonplan:039-pollen-demand-receipts
create table pollen_demand_receipts (
    operation_id uuid primary key,
    season_plan_id uuid not null,
    material_revision bigint not null,
    actor_id uuid not null,
    calculated_at timestamptz not null,
    evidence jsonb not null,
    foreign key (season_plan_id, material_revision) references season_plan_material_revisions(season_plan_id, material_revision),
    check (((evidence#>>'{command,operationId}')::uuid = operation_id
        and (evidence#>>'{command,planId}')::uuid = season_plan_id
        and (evidence#>>'{command,materialRevision}')::bigint = material_revision
        and (evidence#>>'{input,plan,id}')::uuid = season_plan_id
        and (evidence#>>'{input,plan,materialRevision}')::bigint = material_revision
        and (evidence->>'actorId')::uuid = actor_id and (evidence->>'calculatedAt')::timestamptz = calculated_at
        and jsonb_typeof(evidence#>'{input,history}') = 'array' and (evidence#>>'{estimate,grams}')::integer > 0
        and length(trim(evidence#>>'{estimate,policyVersion}')) > 0) is true)
);
revoke all on pollen_demand_receipts from public, seasonplan_runtime;
grant select, insert on pollen_demand_receipts to seasonplan_runtime;
create trigger pollen_demand_receipts_no_change before update or delete on pollen_demand_receipts
for each row execute function prevent_material_revision_mutation();
create trigger pollen_demand_receipts_no_truncate before truncate on pollen_demand_receipts
for each statement execute function prevent_material_revision_mutation();

--changeset seasonplan:039-pollen-amendment-kind splitStatements:false
do $$
declare kind_constraint text;
begin
    select conname into strict kind_constraint from pg_constraint
        where conrelid = 'pollen_operations'::regclass and contype = 'c' and pg_get_constraintdef(oid) like '%''REQUEST''%';
    execute format('alter table pollen_operations drop constraint %I', kind_constraint);
end;
$$;

--changeset seasonplan:039-pollen-amendment-evidence
alter table pollen_operations add constraint pollen_operation_kind check (payload->>'kind' in ('REQUEST','CONFIRM','REJECT','AMEND'));
alter table pollen_operations add constraint pollen_amendment_evidence check (payload->>'kind' <> 'AMEND' or ((
    (payload->>'providerKey')::uuid is not null and (payload->>'reservationId')::uuid is not null
    and (payload->>'amount')::integer > 0 and (payload#>>'{amendment,previousGrams}')::integer > 0
    and (payload->>'amount')::integer <> (payload#>>'{amendment,previousGrams}')::integer
    and length(trim(payload->>'comment')) > 0 and length(trim(payload#>>'{amendment,policyVersion}')) > 0
    and length(trim(payload#>>'{amendment,capabilityVersion}')) > 0
    and payload#>>'{amendment,mode}' in ('IN_PLACE_PENDING','ATOMIC_PENDING_REPLACEMENT')
    and (receipt is null or (receipt->>'status' = 'PENDING' and (receipt->>'seasonPlanId')::uuid = season_plan_id
        and (receipt->>'requestedAmount')::integer = (payload->>'amount')::integer
        and ((receipt->>'id')::uuid = (payload->>'reservationId')::uuid) = (payload#>>'{amendment,mode}' = 'IN_PLACE_PENDING')))) is true));
create index pollen_amendment_replacement on pollen_operations ((payload->>'reservationId'))
    where payload->>'kind' = 'AMEND' and payload#>>'{amendment,mode}' = 'ATOMIC_PENDING_REPLACEMENT' and receipt is not null;

--changeset seasonplan:039-pollen-replacement-binding-guard splitStatements:false
create or replace function validate_pollen_binding_evidence() returns trigger language plpgsql as $$
declare operation pollen_operations%rowtype;
begin
    select * into operation from pollen_operations where id = new.request_operation_id;
    if not found or not coalesce(operation.payload->>'kind' = 'REQUEST'
       or (operation.payload->>'kind' = 'AMEND' and operation.payload#>>'{amendment,mode}' = 'ATOMIC_PENDING_REPLACEMENT'
           and exists(select 1 from pollen_reservation_bindings source_binding where source_binding.reservation_id = (operation.payload->>'reservationId')::uuid
               and source_binding.season_plan_id = new.season_plan_id and source_binding.material_revision = new.material_revision)), false)
       or operation.season_plan_id is distinct from new.season_plan_id
       or operation.material_revision is distinct from new.material_revision
       or operation.receipt is null or (operation.receipt->>'id')::uuid is distinct from new.reservation_id
       or (operation.receipt->>'seasonPlanId')::uuid is distinct from new.season_plan_id then
        raise exception 'binding must reference matching accepted resource evidence' using errcode = '23514';
    end if;
    return new;
end;
$$;

--changeset seasonplan:039-pollen-amendment-insert-guard splitStatements:false
create function guard_pollen_amendment_intent() returns trigger language plpgsql as $$
begin
    if new.payload->>'kind' = 'AMEND' and (new.state <> 'DISPATCHED' or not exists (
        select 1 from pollen_reservation_bindings b where b.reservation_id = (new.payload->>'reservationId')::uuid
            and b.season_plan_id = new.season_plan_id and b.material_revision = new.material_revision
    ) or not exists (
        select 1 from season_plans p where p.id = new.season_plan_id and p.material_revision = new.material_revision
            and p.status not in ('COMPLETED','ARCHIVED','CANCELLED')
    ) or exists (
        select 1 from pollen_operations prior where prior.payload->>'reservationId' = new.payload->>'reservationId'
            and prior.payload#>>'{amendment,mode}' = 'ATOMIC_PENDING_REPLACEMENT' and prior.receipt is not null
    )) then
        raise exception 'amendment intent requires a current non-superseded resource binding' using errcode = '23514';
    end if;
    return new;
end;
$$;

--changeset seasonplan:039-pollen-amendment-trigger
create trigger pollen_amendment_intent_guard before insert on pollen_operations
for each row execute function guard_pollen_amendment_intent();
