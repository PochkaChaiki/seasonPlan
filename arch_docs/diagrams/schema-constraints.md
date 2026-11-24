# Database constraints and storage boundary

Source: `backend/src/main/resources/db/changelog/changes/001–018`.

Legacy local `pollen_reservations` remains in the schema. Current authoritative reservations and consumption are remote; migrations 017–018 add local operation evidence.

The following DDL complements native column/PK/FK models. Migrations remain authoritative for replacement/drop ordering and function bodies.

## season_plans

```sql
constraint season_plans_status_check check (
        status in ('DRAFT', 'SUBMITTED', 'VERIFIED', 'APPROVED', 'RITUAL_READY', 'ACTIVE', 'COMPLETED', 'ARCHIVED')
    )
```

## season_plans

```sql
constraint season_plans_natural_parameters_object_check check (jsonb_typeof(natural_phenomenon_parameters) = 'object')
```

## season_plans

```sql
constraint season_plans_target_metrics_object_check check (jsonb_typeof(target_climate_metrics) = 'object')
```

## season_plan_target_territories

```sql
constraint season_plan_target_territories_unique unique (season_plan_id, territory)
```

## season_plan_time_windows

```sql
constraint season_plan_time_windows_bounds_check check (starts_at < ends_at)
```

## Index / trigger

```sql
create index season_plan_time_windows_plan_idx on season_plan_time_windows(season_plan_id)
```

## season_plan_time_windows

```sql
add constraint season_plan_time_windows_no_overlap
    exclude using gist (
        season_plan_id with =,
        tstzrange(starts_at, ends_at, '[)') with &&
    )
```

## readiness_checklist_items

```sql
constraint readiness_checklist_items_unique unique (season_plan_id, item_key)
```

## readiness_checklist_items

```sql
constraint readiness_checklist_items_completion_check check (
        (complete = false and completed_at is null) or (complete = true)
    )
```

## pollen_reservations

```sql
constraint pollen_reservations_status_check check (status in ('PENDING', 'CONFIRMED', 'REJECTED'))
```

## pollen_reservations

```sql
constraint pollen_reservations_requested_amount_check check (requested_amount > 0)
```

## pollen_reservations

```sql
constraint pollen_reservations_confirmed_amount_check check (
        confirmed_amount is null or confirmed_amount > 0
    )
```

## pollen_reservations

```sql
constraint pollen_reservations_confirmed_state_check check (
        (status = 'CONFIRMED' and confirmed_amount is not null and confirmed_by is not null)
        or (status <> 'CONFIRMED')
    )
```

## Index / trigger

```sql
create index pollen_reservations_plan_idx on pollen_reservations(season_plan_id)
```

## magic_tasks

```sql
constraint magic_tasks_status_check check (status in ('TODO', 'READY', 'BLOCKED'))
```

## magic_tasks

```sql
constraint magic_tasks_time_window_check check (starts_at < ends_at)
```

## Index / trigger

```sql
create index magic_tasks_plan_idx on magic_tasks(season_plan_id)
```

## fairy_assignments

```sql
constraint fairy_assignments_status_check check (status in ('PROPOSED', 'CONFIRMED'))
```

## fairy_assignments

```sql
constraint fairy_assignments_unique_role unique (magic_task_id, fairy_id, role)
```

## Index / trigger

```sql
create index fairy_assignments_task_idx on fairy_assignments(magic_task_id)
```

## Index / trigger

```sql
create index fairy_assignments_fairy_idx on fairy_assignments(fairy_id)
```

## ritual_sessions

```sql
constraint ritual_sessions_validation_status_check check (validation_status in ('PENDING', 'VALID', 'INVALID'))
```

## ritual_sessions

```sql
constraint ritual_sessions_result_object_check check (jsonb_typeof(validation_result) = 'object')
```

## Index / trigger

```sql
create index climate_metrics_plan_measured_idx on climate_metrics(season_plan_id, measured_at desc)
```

## magic_incidents

```sql
constraint magic_incidents_severity_check check (severity in ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL'))
```

## magic_incidents

```sql
constraint magic_incidents_status_check check (status in ('OPEN', 'IN_PROGRESS', 'RESOLVED', 'CLOSED'))
```

## magic_incidents

```sql
constraint magic_incidents_closed_state_check check (
        (status in ('RESOLVED', 'CLOSED') and closed_at is not null)
        or (status not in ('RESOLVED', 'CLOSED'))
    )
```

## Index / trigger

```sql
create index magic_incidents_plan_status_idx on magic_incidents(season_plan_id, status)
```

## correction_actions

```sql
constraint correction_actions_status_check check (status in ('OPEN', 'IN_PROGRESS', 'DONE', 'CANCELLED'))
```

## Index / trigger

```sql
create index correction_actions_incident_idx on correction_actions(magic_incident_id)
```

## season_reports

```sql
constraint season_reports_type_check check (report_type in ('PDF', 'HTML', 'JSON'))
```

## season_reports

```sql
constraint season_reports_status_check check (status in ('GENERATED', 'EXPORTED'))
```

## season_reports

```sql
constraint season_reports_content_object_check check (jsonb_typeof(content) = 'object')
```

## Index / trigger

```sql
create index season_reports_plan_idx on season_reports(season_plan_id)
```

## audit_log_entries

```sql
constraint audit_log_entries_action_check check (
        action in (
            'SEASON_PLAN_CREATED',
            'SEASON_PLAN_UPDATED',
            'SEASON_PLAN_SUBMITTED',
            'SEASON_PLAN_APPROVED',
            'SEASON_PLAN_RETURNED',
            'POLLEN_RESERVATION_CONFIRMED',
            'POLLEN_RESERVATION_REJECTED',
            'MAGIC_TASK_CREATED',
            'FAIRY_ASSIGNED',
            'SEASON_MARKED_RITUAL_READY'
        )
    )
```

## audit_log_entries

```sql
constraint audit_log_entries_details_object_check check (jsonb_typeof(details) = 'object')
```

## Index / trigger

```sql
create index audit_log_entries_plan_created_idx on audit_log_entries(season_plan_id, created_at)
```

## Index / trigger

```sql
create index audit_log_entries_action_idx on audit_log_entries(action)
```

## Index / trigger

```sql
create trigger audit_log_entries_no_update
before update on audit_log_entries
for each row execute function prevent_audit_log_mutation()
```

## Index / trigger

```sql
create trigger audit_log_entries_no_delete
before delete on audit_log_entries
for each row execute function prevent_audit_log_mutation()
```

## users

```sql
constraint users_username_check check (username ~ '^[a-z0-9][a-z0-9._-]{0,99}$')
```

## local_credentials

```sql
constraint local_credentials_password_hash_check check (password_hash like '{%}%')
```

## user_roles

```sql
primary key (user_id, role)
```

## user_roles

```sql
constraint user_roles_catalog_check check (role in (
        'FAIRY_PLANNER', 'CHIEF_GUARDIAN', 'TALENT_COORDINATOR', 'POLLEN_GUARDIAN',
        'CLIMATE_BALANCER', 'MAGIC_ANOMALY_CONTROLLER', 'FAIRY_PARTICIPANT'
    ))
```

## spring_session

```sql
constraint spring_session_pk primary key (primary_id)
```

## Index / trigger

```sql
create unique index spring_session_ix1 on spring_session (session_id)
```

## Index / trigger

```sql
create index spring_session_ix2 on spring_session (expiry_time)
```

## Index / trigger

```sql
create index spring_session_ix3 on spring_session (principal_name)
```

## spring_session_attributes

```sql
constraint spring_session_attributes_pk primary key (session_primary_id, attribute_name)
```

## spring_session_attributes

```sql
constraint spring_session_attributes_fk foreign key (session_primary_id) references spring_session(primary_id) on delete cascade
```

## Index / trigger

```sql
create unique index users_one_system_admin on users (system_admin) where system_admin
```

## audit_log_entries

```sql
drop constraint audit_log_entries_action_check
```

## audit_log_entries

```sql
add constraint audit_log_entries_action_check check (
    action in ('SEASON_PLAN_CREATED', 'SEASON_PLAN_UPDATED', 'SEASON_PLAN_SUBMITTED',
        'SEASON_PLAN_VERIFIED', 'SEASON_PLAN_APPROVED', 'SEASON_PLAN_RETURNED',
        'POLLEN_RESERVATION_CONFIRMED', 'POLLEN_RESERVATION_REJECTED',
        'MAGIC_TASK_CREATED', 'FAIRY_ASSIGNED', 'SEASON_MARKED_RITUAL_READY')
)
```

## season_plans

```sql
add constraint season_plans_approval_conditions_array_check
    check (jsonb_typeof(approval_conditions) = 'array')
```

## notification_outbox_deliveries

```sql
primary key (event_id, recipient, channel)
```

## Index / trigger

```sql
create index notification_outbox_due_idx on notification_outbox_deliveries(status, next_attempt_at)
```

## notification_inbox

```sql
primary key (event_id, recipient)
```

## Index / trigger

```sql
create index notification_inbox_recipient_newest_idx on notification_inbox(recipient, occurred_at desc, event_id desc)
```

## climate_metrics

```sql
add constraint climate_metrics_canonical_check check (canonical is null or (canonical and season_plan_id is not null and source_event_id is not null and btrim(source_event_id) <> '' and target_value is not null and tolerance > 0 and btrim(source) <> '' and metric_key in ('temperature','humidity','pollen_density') and ((metric_key = 'temperature' and unit = 'CELSIUS') or (metric_key = 'humidity' and unit = 'PERCENT') or (metric_key = 'pollen_density' and unit = 'G_PER_M3'))) is true)
```

## Index / trigger

```sql
create unique index climate_metrics_import_key_unique on climate_metrics(source, source_event_id) where canonical
```

## magic_incidents

```sql
drop constraint magic_incidents_closed_state_check
```

## magic_incidents

```sql
add constraint magic_incidents_closed_state_check check (canonical is true or ((status in ('RESOLVED', 'CLOSED') and closed_at is not null) or status not in ('RESOLVED', 'CLOSED')))
```

## magic_incidents

```sql
add constraint magic_incidents_canonical_check check ((canonical is null or (canonical and incident_type in ('RITUAL','POLLEN','CLIMATE','ASSIGNMENT','SECURITY') and cause is not null and btrim(cause) <> '' and consequences is not null and btrim(consequences) <> '' and btrim(opened_by) <> '')) is true)
```

## magic_incidents

```sql
add constraint magic_incidents_id_plan_unique unique (id, season_plan_id)
```

## correction_actions

```sql
add constraint correction_actions_incident_plan_fk foreign key (magic_incident_id, season_plan_id) references magic_incidents(id, season_plan_id)
```

## correction_actions

```sql
add constraint correction_actions_canonical_check check ((canonical is null or (canonical and season_plan_id is not null and deduplication_key is not null and btrim(deduplication_key) <> '' and btrim(description) <> '' and assigned_to is not null and btrim(assigned_to) <> '' and due_at is not null and (status <> 'CANCELLED' or (cancellation_reason is not null and btrim(cancellation_reason) <> '')))) is true)
```

## Index / trigger

```sql
create unique index correction_actions_dedupe_unique on correction_actions(deduplication_key) where canonical
```

## ritual_sessions

```sql
add constraint ritual_sessions_canonical_check check ((canonical is null or (canonical and attempt > 0 and starter is not null and btrim(starter) <> '' and started_at is not null and (completed_at is null or completed_at >= started_at) and ((result is null and completed_at is null and failure_code is null and failure_message is null) or (result = 'SUCCESS' and completed_at is not null and failure_code is null and failure_message is null) or (result = 'FAILED' and completed_at is not null and failure_code is not null and btrim(failure_code) <> '' and failure_message is not null and btrim(failure_message) <> '')))) is true)
```

## Index / trigger

```sql
create unique index ritual_sessions_attempt_unique on ritual_sessions(season_plan_id, attempt) where canonical
```

## Index / trigger

```sql
create unique index ritual_sessions_active_unique on ritual_sessions(season_plan_id) where canonical and result is null
```

## Index / trigger

```sql
create unique index ritual_sessions_success_unique on ritual_sessions(season_plan_id) where canonical and result = 'SUCCESS'
```

## ritual_session_participants

```sql
primary key(session_id, position)
```

## ritual_session_events

```sql
primary key(session_id, position)
```

## Index / trigger

```sql
create function execution_require_canonical_insert() returns trigger language plpgsql as FUNCTION_BODY
```

## Index / trigger

```sql
create trigger climate_metrics_require_canonical before insert on climate_metrics for each row execute function execution_require_canonical_insert()
```

## Index / trigger

```sql
create trigger magic_incidents_require_canonical before insert on magic_incidents for each row execute function execution_require_canonical_insert()
```

## Index / trigger

```sql
create trigger correction_actions_require_canonical before insert on correction_actions for each row execute function execution_require_canonical_insert()
```

## Index / trigger

```sql
create trigger ritual_sessions_require_canonical before insert on ritual_sessions for each row execute function execution_require_canonical_insert()
```

## Index / trigger

```sql
create function execution_immutable_metric() returns trigger language plpgsql as FUNCTION_BODY
```

## Index / trigger

```sql
create trigger climate_metrics_immutable before update or delete on climate_metrics for each row when (old.canonical) execute function execution_immutable_metric()
```

## Index / trigger

```sql
create function execution_immutable_incident_identity() returns trigger language plpgsql as FUNCTION_BODY
```

## Index / trigger

```sql
create trigger magic_incidents_immutable before update or delete on magic_incidents for each row when (old.canonical) execute function execution_immutable_incident_identity()
```

## Index / trigger

```sql
create function execution_immutable_action() returns trigger language plpgsql as FUNCTION_BODY
```

## Index / trigger

```sql
create trigger correction_actions_immutable before update or delete on correction_actions for each row when (old.canonical) execute function execution_immutable_action()
```

## Index / trigger

```sql
create function ritual_immutable_session() returns trigger language plpgsql as FUNCTION_BODY
```

## Index / trigger

```sql
create trigger ritual_session_immutable before update or delete on ritual_sessions for each row when (old.canonical) execute function ritual_immutable_session()
```

## Index / trigger

```sql
create function ritual_success_exclusivity() returns trigger language plpgsql as FUNCTION_BODY
```

## Index / trigger

```sql
create trigger ritual_success_exclusivity_before before insert or update of result on ritual_sessions for each row when (new.canonical) execute function ritual_success_exclusivity()
```

## Index / trigger

```sql
create function ritual_validate_snapshot() returns trigger language plpgsql as FUNCTION_BODY
```

## Index / trigger

```sql
create constraint trigger ritual_validate_snapshot_after after insert or update on ritual_sessions deferrable initially deferred for each row when (new.canonical) execute function ritual_validate_snapshot()
```

## Index / trigger

```sql
create function ritual_immutable_child() returns trigger language plpgsql as FUNCTION_BODY
```

## Index / trigger

```sql
create function ritual_participant_insert_guard() returns trigger language plpgsql as FUNCTION_BODY
```

## Index / trigger

```sql
create trigger ritual_participants_immutable before insert or update or delete on ritual_session_participants for each row execute function ritual_participant_insert_guard()
```

## Index / trigger

```sql
create trigger ritual_events_immutable before insert or update or delete on ritual_session_events for each row execute function ritual_immutable_child()
```

## season_plans

```sql
add constraint season_plans_execution_rules_object_check check (execution_rules is null or jsonb_typeof(execution_rules) = 'object')
```

## magic_tasks

```sql
drop constraint magic_tasks_status_check
```

## magic_tasks

```sql
add constraint magic_tasks_status_check check (status in ('TODO', 'READY', 'BLOCKED', 'COMPLETED', 'CANCELLED'))
```

## audit_log_entries

```sql
drop constraint audit_log_entries_action_check
```

## audit_log_entries

```sql
add constraint audit_log_entries_action_check check (
    action in ('SEASON_PLAN_CREATED','SEASON_PLAN_UPDATED','SEASON_PLAN_SUBMITTED','SEASON_PLAN_VERIFIED',
        'SEASON_PLAN_APPROVED','SEASON_PLAN_RETURNED','POLLEN_RESERVATION_CONFIRMED','POLLEN_RESERVATION_REJECTED',
        'MAGIC_TASK_CREATED','MAGIC_TASK_UPDATED','FAIRY_ASSIGNED','SEASON_MARKED_RITUAL_READY',
        'RITUAL_SESSION_STARTED','RITUAL_EVENT_RECORDED','RITUAL_SESSION_FINISHED','SEASON_PLAN_ACTIVATED',
        'CLIMATE_METRIC_RECORDED','MAGIC_INCIDENT_REGISTERED','MAGIC_INCIDENT_RESOLVED','MAGIC_INCIDENT_REOPENED',
        'INCIDENT_SEVERITY_CHANGED','CORRECTION_ACTION_CREATED','CORRECTION_ACTION_CHANGED',
        'SEASON_REPORT_GENERATED','SEASON_REPORT_APPROVED','SEASON_PLAN_COMPLETED','SEASON_PLAN_ARCHIVED',
        'POLLEN_CONSUMPTION_RECORDED')
)
```

## Index / trigger

```sql
create function season_plan_execution_rules_immutable() returns trigger language plpgsql as FUNCTION_BODY
```

## Index / trigger

```sql
create trigger season_plan_execution_rules_immutable_before before update of execution_rules on season_plans
for each row execute function season_plan_execution_rules_immutable()
```

## season_plans

```sql
drop constraint season_plans_status_check
```

## season_plans

```sql
add constraint season_plans_status_check check (
    status in ('DRAFT','SUBMITTED','VERIFIED','APPROVED','RITUAL_READY','ACTIVE',
               'CORRECTION','EMERGENCY','COMPLETED','ARCHIVED','CANCELLED')
)
```

## audit_log_entries

```sql
drop constraint audit_log_entries_action_check
```

## audit_log_entries

```sql
add constraint audit_log_entries_action_check check (
    action in ('SEASON_PLAN_CREATED','SEASON_PLAN_UPDATED','SEASON_PLAN_SUBMITTED','SEASON_PLAN_VERIFIED',
      'SEASON_PLAN_APPROVED','SEASON_PLAN_RETURNED','POLLEN_RESERVATION_CONFIRMED','POLLEN_RESERVATION_REJECTED',
      'MAGIC_TASK_CREATED','MAGIC_TASK_UPDATED','FAIRY_ASSIGNED','SEASON_MARKED_RITUAL_READY',
      'RITUAL_SESSION_STARTED','RITUAL_EVENT_RECORDED','RITUAL_SESSION_FINISHED','SEASON_PLAN_ACTIVATED',
      'CLIMATE_METRIC_RECORDED','MAGIC_INCIDENT_REGISTERED','MAGIC_INCIDENT_RESOLVED','MAGIC_INCIDENT_REOPENED',
      'INCIDENT_SEVERITY_CHANGED','CORRECTION_ACTION_CREATED','CORRECTION_ACTION_CHANGED',
      'SEASON_REPORT_GENERATED','SEASON_REPORT_APPROVED','SEASON_PLAN_COMPLETED','SEASON_PLAN_ARCHIVED',
      'POLLEN_CONSUMPTION_RECORDED','SEASON_EMERGENCY_ENTERED')
)
```

## Index / trigger

```sql
create trigger audit_log_entries_no_truncate
before truncate on audit_log_entries
for each statement execute function prevent_audit_log_mutation()
```

## season_plan_material_revisions

```sql
primary key (season_plan_id, material_revision)
```

## season_plan_material_revisions

```sql
check ((snapshot #>> '{stamp,number}')::bigint = material_revision)
```

## season_plan_material_revisions

```sql
check ((snapshot ->> 'seasonPlanId')::uuid = season_plan_id)
```

## season_plan_material_revisions

```sql
check (snapshot #>> '{stamp,reason}' in ('CREATE', 'EDIT', 'LEGACY_BASELINE'))
```

## Index / trigger

```sql
create function prevent_material_revision_mutation() returns trigger language plpgsql as FUNCTION_BODY
```

## Index / trigger

```sql
create trigger material_revisions_no_change before update or delete on season_plan_material_revisions
for each row execute function prevent_material_revision_mutation()
```

## Index / trigger

```sql
create trigger material_revisions_no_truncate before truncate on season_plan_material_revisions
for each statement execute function prevent_material_revision_mutation()
```

## pollen_operations

```sql
foreign key (season_plan_id, material_revision) references season_plan_material_revisions(season_plan_id, material_revision)
```

## pollen_operations

```sql
check ((payload ->> 'planId')::uuid = season_plan_id)
```

## pollen_operations

```sql
check ((payload ->> 'materialRevision')::bigint = material_revision)
```

## pollen_operations

```sql
check (payload ->> 'kind' in ('REQUEST','CONFIRM','REJECT'))
```

## pollen_operations

```sql
check ((state in ('RECEIVED','APPLIED','OBSOLETE')) = (receipt is not null))
```

## pollen_operations

```sql
check ((state = 'DENIED') = (denial_field is not null))
```

## Index / trigger

```sql
create index pollen_operations_unresolved on pollen_operations(season_plan_id, state)
```

## pollen_reservation_bindings

```sql
foreign key (season_plan_id, material_revision) references season_plan_material_revisions(season_plan_id, material_revision)
```

## Index / trigger

```sql
create function protect_pollen_operation_evidence() returns trigger language plpgsql as FUNCTION_BODY
```

## Index / trigger

```sql
create trigger pollen_operations_evidence before update or delete on pollen_operations
for each row execute function protect_pollen_operation_evidence()
```

## Index / trigger

```sql
create trigger pollen_operations_no_truncate before truncate on pollen_operations
for each statement execute function prevent_material_revision_mutation()
```

## Index / trigger

```sql
create trigger pollen_bindings_no_change before update or delete on pollen_reservation_bindings
for each row execute function prevent_material_revision_mutation()
```

## Index / trigger

```sql
create trigger pollen_bindings_no_truncate before truncate on pollen_reservation_bindings
for each statement execute function prevent_material_revision_mutation()
```

## Index / trigger

```sql
create function validate_pollen_binding_evidence() returns trigger language plpgsql as FUNCTION_BODY
```

## Index / trigger

```sql
create trigger pollen_binding_evidence before insert on pollen_reservation_bindings
for each row execute function validate_pollen_binding_evidence()
```

## pollen_consumption_operations

```sql
check (jsonb_typeof(intent) = 'object'
        and intent ->> 'id' is not null and intent ->> 'planId' is not null
        and intent ->> 'materialRevision' is not null and intent ->> 'clientKey' is not null
        and intent ->> 'amount' is not null and intent ->> 'actorId' is not null
        and intent ->> 'createdAt' is not null and intent ->> 'state' is not null)
```

## pollen_consumption_operations

```sql
check ((intent ->> 'clientKey')::uuid is not null)
```

## pollen_consumption_operations

```sql
check (jsonb_typeof(intent -> 'createdAt') in ('string','number'))
```

## pollen_consumption_operations

```sql
check (receipt is null or (jsonb_typeof(receipt) = 'object'
        and receipt ->> 'planId' is not null and receipt ->> 'clientKey' is not null
        and receipt ->> 'amount' is not null and receipt ->> 'reservationId' is not null
        and receipt ->> 'confirmedGrams' is not null and receipt ->> 'actualGrams' is not null
        and receipt ->> 'version' is not null))
```

## pollen_consumption_operations

```sql
foreign key (season_plan_id, material_revision) references season_plan_material_revisions(season_plan_id, material_revision)
```

## pollen_consumption_operations

```sql
check ((intent ->> 'id')::uuid = id)
```

## pollen_consumption_operations

```sql
check ((intent ->> 'planId')::uuid = season_plan_id)
```

## pollen_consumption_operations

```sql
check ((intent ->> 'materialRevision')::bigint = material_revision)
```

## pollen_consumption_operations

```sql
check ((intent ->> 'amount')::numeric > 0)
```

## pollen_consumption_operations

```sql
check (length(intent ->> 'actorId') > 0)
```

## pollen_consumption_operations

```sql
check ((state in ('RECEIVED','APPLIED','QUARANTINED')) = (receipt is not null))
```

## pollen_consumption_operations

```sql
check (state <> 'APPLIED' or (
        receipt ->> 'planId' = intent ->> 'planId' and receipt ->> 'clientKey' = intent ->> 'clientKey'
        and (receipt ->> 'amount')::numeric = (intent ->> 'amount')::numeric
        and (intent ->> 'expectedReservationId' is null or receipt ->> 'reservationId' = intent ->> 'expectedReservationId')))
```

## Index / trigger

```sql
create unique index pollen_consumption_client_key on pollen_consumption_operations (season_plan_id, (intent ->> 'clientKey'))
```

## Index / trigger

```sql
create index pollen_consumption_unresolved on pollen_consumption_operations(season_plan_id, state)
```

## Index / trigger

```sql
create function protect_consumption_evidence() returns trigger language plpgsql as FUNCTION_BODY
```

## Index / trigger

```sql
create trigger consumption_evidence before update or delete on pollen_consumption_operations
for each row execute function protect_consumption_evidence()
```

## Index / trigger

```sql
create trigger consumption_no_truncate before truncate on pollen_consumption_operations
for each statement execute function prevent_material_revision_mutation()
```

