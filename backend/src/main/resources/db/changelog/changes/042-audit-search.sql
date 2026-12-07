--liquibase formatted sql

--changeset seasonplan:042-audit-search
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
      'SEASON_OPERATIONAL_DECISION','EMERGENCY_OPERATION_AUTHORIZED','POLLEN_DEMAND_CALCULATED','POLLEN_RESERVATION_AMENDED','POLLEN_CAPACITY_DEFICIT')
);

alter table audit_log_entries add column object_id varchar(200) check (length(trim(object_id)) > 0);
alter table audit_log_entries add column payload_hash varchar(80) check (payload_hash ~ '^sha256-v1:[0-9a-f]{64}$');
create index audit_log_entries_created_id_idx on audit_log_entries(created_at desc, id desc);
create index audit_log_entries_actor_created_idx on audit_log_entries(actor_id, created_at desc, id desc);
create index audit_log_entries_object_created_idx on audit_log_entries((coalesce(object_id, season_plan_id::text)), created_at desc, id desc);

--changeset seasonplan:042-audit-payload-hash splitStatements:false
-- Hash new rows only. Leave historical rows unsealed; do not rewrite audit history.
create function seal_audit_payload() returns trigger language plpgsql as $$
begin
    new.object_id := coalesce(new.object_id, new.season_plan_id::text);
    new.payload_hash := 'sha256-v1:' || encode(sha256(convert_to(jsonb_build_array(
        new.id, new.season_plan_id, new.object_id, new.action, new.actor_id,
        (extract(epoch from new.created_at) * 1000000)::bigint, new.comment, new.details
    )::text, 'UTF8')), 'hex');
    return new;
end $$;
create trigger audit_log_entries_seal before insert on audit_log_entries
for each row execute function seal_audit_payload();
