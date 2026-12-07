--liquibase formatted sql

--changeset seasonplan:043-bounded-read-indexes
create index season_plans_updated_page_idx on season_plans(updated_at desc, id desc);
create index season_plans_status_page_idx on season_plans(status, updated_at desc, id desc);
create index season_plans_creator_page_idx on season_plans(created_by, updated_at desc, id desc);
create index season_plans_editor_page_idx on season_plans(updated_by, updated_at desc, id desc);
create index season_plans_type_prefix_idx on season_plans(lower(season_type) text_pattern_ops);
create index season_plan_territory_search_idx on season_plan_target_territories(territory, season_plan_id);

create index magic_tasks_page_idx on magic_tasks(season_plan_id, id);
create index magic_tasks_status_page_idx on magic_tasks(season_plan_id, status, id);
create index magic_tasks_talent_page_idx on magic_tasks(season_plan_id, required_talent, id);
create index magic_tasks_overdue_page_idx on magic_tasks(season_plan_id, ends_at, id) where status not in ('COMPLETED','CANCELLED');

create index magic_incidents_page_idx on magic_incidents(season_plan_id, opened_at desc, id desc) where canonical;
create index magic_incidents_severity_page_idx on magic_incidents(season_plan_id, severity, opened_at desc, id desc) where canonical;
create index magic_incidents_status_page_idx on magic_incidents(season_plan_id, status, opened_at desc, id desc) where canonical;
create index magic_incidents_active_page_idx on magic_incidents(season_plan_id, opened_at desc, id desc) where canonical and status in ('OPEN','IN_PROGRESS');
create index magic_incidents_legacy_idx on magic_incidents(season_plan_id) where canonical is null;
create index response_history_incident_page_idx on response_command_history(season_plan_id, incident_id, recorded_at desc, operation_id desc);

create index climate_metrics_history_page_idx on climate_metrics(season_plan_id, measured_at desc, id desc) where canonical;
create index climate_metrics_key_page_idx on climate_metrics(season_plan_id, metric_key, measured_at desc, id desc) where canonical;
create index climate_metrics_legacy_idx on climate_metrics(season_plan_id) where canonical is null;
create index measurement_evidence_territory_idx on measurement_evidence(territory, metric_id);

create index pollen_last_applied_reservation_idx on pollen_operations(season_plan_id, material_revision, created_at desc, id desc) where state = 'APPLIED';
create index audit_log_entries_plan_page_idx on audit_log_entries(season_plan_id, created_at desc, id desc);
create index audit_log_entries_action_page_idx on audit_log_entries(action, created_at desc, id desc);
