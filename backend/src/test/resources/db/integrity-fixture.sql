-- TestPlan_solo §5.2.1, dataset 1. One runtime transaction in a fresh PostgreSQL 14 DB.
insert into season_plans (id, season_type, status, natural_phenomenon_parameters,
    target_climate_metrics, created_by, updated_by, material_revision, material_revision_reason,
    material_revision_actor, material_revision_at)
values ('00000000-0000-0000-0000-000000000001', 'SPRING', 'DRAFT', '{"rain":"normal"}',
    '{"temperature":20}', 'db-test', 'db-test', 1, 'CREATE', 'db-test', '2030-02-01 09:00Z');

insert into season_plan_target_territories (id, season_plan_id, territory)
select gen_random_uuid(), id, 'north-grove' from season_plans;
insert into season_plan_time_windows (id, season_plan_id, starts_at, ends_at)
select gen_random_uuid(), id, '2030-03-01 09:00Z', '2030-03-01 12:00Z' from season_plans;
insert into season_plan_material_revisions (season_plan_id, material_revision, snapshot)
select id, 1, jsonb_build_object('seasonPlanId', id,
    'stamp', '{"number":1,"actorId":"db-test","capturedAt":"2030-02-01T09:00:00Z","reason":"CREATE"}'::jsonb,
    'material', '{"seasonType":"SPRING","targetTerritories":["north-grove"],
      "timeWindows":[{"start":"2030-03-01T09:00:00","end":"2030-03-01T12:00:00"}],
      "naturalPhenomenonParameters":{"rain":"normal"},"targetClimateMetrics":{"temperature":20}}'::jsonb)
from season_plans;

insert into magic_tasks (id, season_plan_id, title, required_talent, category, starts_at, ends_at,
    status, created_by, updated_by)
select '00000000-0000-0000-0000-000000000005', id, 'Rain', 'WATER', 'WEATHER', '2030-03-01 09:00Z', '2030-03-01 10:00Z',
    'TODO', 'db-test', 'db-test' from season_plans;
insert into fairy_assignments (id, magic_task_id, fairy_id, role, talent, status, created_by, updated_by)
select gen_random_uuid(), id, 'fairy-1', 'RITUAL_LEAD', 'WATER', 'PROPOSED', 'db-test', 'db-test'
from magic_tasks;

insert into pollen_reservations (id, season_plan_id, requested_amount, status)
select '00000000-0000-0000-0000-000000000002', id, 1000, 'PENDING' from season_plans;
insert into pollen_operations (id, season_plan_id, material_revision, payload, state, receipt, created_at)
select gen_random_uuid(), season_plan_id, 1,
    jsonb_build_object('kind','REQUEST','planId',season_plan_id,'materialRevision',1,'amount',1000),
    'APPLIED', jsonb_build_object('id',id,'seasonPlanId',season_plan_id,'requestedAmount',1000,
    'status','PENDING'), '2030-02-02 09:00Z' from pollen_reservations;
insert into pollen_reservation_bindings (reservation_id, season_plan_id, material_revision, request_operation_id)
select (receipt->>'id')::uuid, season_plan_id, material_revision, id from pollen_operations;

insert into ritual_sessions (id, season_plan_id, validation_status, canonical, attempt, starter, started_at)
select '00000000-0000-0000-0000-000000000007', id, 'VALID', true, 1, 'coordinator', '2030-03-01 09:00Z' from season_plans;
insert into ritual_session_participants (session_id, position, fairy_id, role, confirmed_at)
select id, 0, 'fairy-1', 'RITUAL_LEAD', '2030-03-01 08:55Z' from ritual_sessions;
insert into ritual_session_events (session_id, position, occurred_at, event_type, payload, actor_id)
select id, 0, '2030-03-01 09:01Z', 'LAUNCH_VALIDATED', 'ok', 'coordinator' from ritual_sessions;
update ritual_sessions set participants_sealed = true, result = 'SUCCESS', completed_at = '2030-03-01 09:02Z';

insert into climate_metrics (id, season_plan_id, metric_key, metric_value, unit, source,
    source_event_id, target_value, tolerance, measured_at, canonical)
select '00000000-0000-0000-0000-000000000006', id, 'temperature', 23.0000000001, 'CELSIUS', 'db-test', 'event-1',
    20, 1, '2030-03-01 09:00:00.123456Z', true from season_plans;
insert into magic_incidents (id, season_plan_id, severity, status, opened_by, canonical,
    incident_type, cause, consequences)
select gen_random_uuid(), id, 'MEDIUM', 'OPEN', 'db-test', true, 'CLIMATE', 'heat', 'early bloom'
from season_plans;
insert into correction_actions (id, season_plan_id, magic_incident_id, description, status,
    assigned_to, due_at, canonical, deduplication_key)
select gen_random_uuid(), season_plan_id, id, 'Cool grove', 'DONE', 'balancer', '2030-03-01 11:00Z',
    true, 'cool-1' from magic_incidents;

insert into season_reports (id, season_plan_id, report_type, status, content, generated_by, generated_at)
select '00000000-0000-0000-0000-000000000003', id, 'JSON', 'GENERATED', '{"temperature":23}',
    'db-test', '2030-03-01 11:00Z' from season_plans;
insert into season_report_versions (id, season_plan_id, version, title, status, season_type, payload)
select '00000000-0000-0000-0000-000000000004', id, 1, 'Spring results', 'DRAFT', 'SPRING',
    '{"id":"00000000-0000-0000-0000-000000000004","seasonPlanId":"00000000-0000-0000-0000-000000000001",
      "version":1,"title":"Spring results","status":"DRAFT","blockers":[],"createdBy":"db-test",
      "createdAt":"2030-03-01T11:00:00Z","snapshot":{"seasonType":"SPRING","catalogVersion":"v1",
      "territories":["north-grove"],"phenomena":{"rain":"normal"},"targets":{"temperature":20},
      "tasks":[{"id":"00000000-0000-0000-0000-000000000005","title":"Rain","completed":true,"participants":[]}],
      "metrics":[{"id":"00000000-0000-0000-0000-000000000006","seasonPlanId":"00000000-0000-0000-0000-000000000001",
        "source":"db-test","sourceEventId":"event-1","definition":"TEMPERATURE","value":23.0000000001,
        "target":20,"tolerance":1,"deviationScore":3.0000,"observedAt":"2030-03-01T09:00:00.123456Z"}],
      "incidents":[],"actions":[],"rituals":[{"id":"00000000-0000-0000-0000-000000000007",
        "seasonPlanId":"00000000-0000-0000-0000-000000000001","attempt":1,"starter":"coordinator",
        "startedAt":"2030-03-01T09:00:00Z","completedAt":"2030-03-01T09:02:00Z","result":"SUCCESS",
        "participants":[{"fairyId":"fairy-1","role":"RITUAL_LEAD","confirmedAt":"2030-03-01T08:55:00Z"}],
        "events":[{"occurredAt":"2030-03-01T09:01:00Z","type":"LAUNCH_VALIDATED","payload":"ok","actorId":"coordinator"}]}],
      "pollen":{"reservationId":"00000000-0000-0000-0000-000000000002","confirmedGrams":1000,"actualGrams":800,
        "sourceVersion":"v1"},"materialRevision":1}}'
from season_plans;
insert into season_report_versions (id, season_plan_id, version, title, status, season_type, payload)
select id, season_plan_id, version, title, 'APPROVED', season_type,
    payload || '{"status":"APPROVED","approvedBy":"chief","approvedAt":"2030-03-01T11:30:00Z"}'::jsonb
from season_report_versions where status = 'DRAFT';
update season_plans set status = 'ARCHIVED';
insert into audit_log_entries (id, season_plan_id, action, actor_id, created_at, comment)
select gen_random_uuid(), id, 'SEASON_PLAN_ARCHIVED', 'chief', '2030-03-01 12:00Z', 'archived'
from season_plans;
