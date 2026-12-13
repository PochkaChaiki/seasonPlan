--liquibase formatted sql

--changeset seasonplan:048-pollen-exact-reservation-grams splitStatements:false
create function pollen_exact_positive_grams(value jsonb) returns boolean
language sql immutable as $$
    select case when jsonb_typeof(value) = 'number' then
        (value#>>'{}')::numeric > 0
        and (value#>>'{}')::numeric = trunc((value#>>'{}')::numeric, 3)
    else false end;
$$;

--changeset seasonplan:048-pollen-reservation-decimal-guards
alter table pollen_operations drop constraint pollen_amendment_evidence;
alter table pollen_operations add constraint pollen_amendment_evidence check (payload->>'kind' <> 'AMEND' or ((
    (payload->>'providerKey')::uuid is not null and (payload->>'reservationId')::uuid is not null
    and pollen_exact_positive_grams(payload->'amount')
    and pollen_exact_positive_grams(payload#>'{amendment,previousGrams}')
    and (payload->>'amount')::numeric <> (payload#>>'{amendment,previousGrams}')::numeric
    and length(trim(payload->>'comment')) > 0 and length(trim(payload#>>'{amendment,policyVersion}')) > 0
    and length(trim(payload#>>'{amendment,capabilityVersion}')) > 0
    and payload#>>'{amendment,mode}' in ('IN_PLACE_PENDING','ATOMIC_PENDING_REPLACEMENT')
    and (receipt is null or (receipt->>'status' = 'PENDING' and (receipt->>'seasonPlanId')::uuid = season_plan_id
        and (receipt->>'requestedAmount')::numeric = (payload->>'amount')::numeric
        and ((receipt->>'id')::uuid = (payload->>'reservationId')::uuid) = (payload#>>'{amendment,mode}' = 'IN_PLACE_PENDING')))) is true)) not valid;

-- New writes are checked without rewriting or invalidating historical immutable journal rows.
alter table pollen_operations add constraint pollen_reservation_amount_evidence check (((
    (payload->>'kind' = 'REJECT' or pollen_exact_positive_grams(payload->'amount'))
    and (receipt is null or (
        pollen_exact_positive_grams(receipt->'requestedAmount')
        and case when receipt->>'status' = 'CONFIRMED' then
            pollen_exact_positive_grams(receipt->'confirmedAmount')
        else receipt->'confirmedAmount' is null or receipt->'confirmedAmount' = 'null'::jsonb end
    ))
)) is true) not valid;
