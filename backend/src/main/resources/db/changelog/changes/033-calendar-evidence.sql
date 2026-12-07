--liquibase formatted sql
--changeset seasonplan:033-calendar-evidence
create table calendar_validation_evidence (
 id uuid primary key,
 payload jsonb not null,
 check(jsonb_typeof(payload)='object'),
 check(jsonb_exists_all(payload,array['id','evidence','policyVersion','receivedAt'])),
 check((payload->>'id'=id::text) is true),
 check(length(trim(payload->>'policyVersion'))>0),
 check((payload->>'receivedAt')::timestamptz is not null),
 check(jsonb_exists_all(payload->'evidence',array['contractVersion','ruleVersion','snapshotId','request','issuedAt','validFrom','validUntil','findings'])),
 check((payload->'evidence'->>'contractVersion'='calendar-v1-proposed') is true),
 check(length(trim(payload->'evidence'->>'ruleVersion'))>0 and length(trim(payload->'evidence'->>'snapshotId'))>0),
 check(jsonb_typeof(payload->'evidence'->'request')='object' and jsonb_typeof(payload->'evidence'->'findings')='array'),
 check(((payload->'evidence'->>'validFrom')::timestamptz <= (payload->>'receivedAt')::timestamptz
   and (payload->>'receivedAt')::timestamptz < (payload->'evidence'->>'validUntil')::timestamptz
   and (payload->'evidence'->>'issuedAt')::timestamptz <= (payload->>'receivedAt')::timestamptz) is true)
);
grant select,insert on calendar_validation_evidence to seasonplan_runtime;
create trigger calendar_evidence_immutable before update or delete on calendar_validation_evidence for each row execute function protect_work_participation();
create trigger calendar_evidence_no_truncate before truncate on calendar_validation_evidence for each statement execute function protect_work_participation();
