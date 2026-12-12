--liquibase formatted sql

--changeset seasonplan:047-pollen-demand-decimal
alter table pollen_demand_receipts drop constraint pollen_demand_receipts_check;
alter table pollen_demand_receipts add constraint pollen_demand_receipts_check check (((evidence#>>'{command,operationId}')::uuid = operation_id
        and (evidence#>>'{command,planId}')::uuid = season_plan_id
        and (evidence#>>'{command,materialRevision}')::bigint = material_revision
        and (evidence#>>'{input,plan,id}')::uuid = season_plan_id
        and (evidence#>>'{input,plan,materialRevision}')::bigint = material_revision
        and (evidence->>'actorId')::uuid = actor_id and (evidence->>'calculatedAt')::timestamptz = calculated_at
        and jsonb_typeof(evidence#>'{input,history}') = 'array' and jsonb_typeof(evidence#>'{estimate,grams}') = 'number' and (evidence#>>'{estimate,grams}')::numeric > 0
        and (evidence#>>'{estimate,grams}')::numeric = trunc((evidence#>>'{estimate,grams}')::numeric, 3)
        and length(trim(evidence#>>'{estimate,policyVersion}')) > 0) is true);
