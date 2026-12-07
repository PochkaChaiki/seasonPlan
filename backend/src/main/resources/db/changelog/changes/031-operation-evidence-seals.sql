--liquibase formatted sql

--changeset seasonplan:031-operation-evidence-seals
-- No transaction evidence is backfilled for historical sessions/measurements.
alter table ritual_sessions add column recorded_transaction xid8;
alter table ritual_sessions alter column recorded_transaction set default pg_current_xact_id();
alter table climate_metrics add column recorded_transaction xid8;
alter table climate_metrics alter column recorded_transaction set default pg_current_xact_id();

--changeset seasonplan:031-operation-evidence-seal-guards splitStatements:false
create function seal_execution_record_transaction() returns trigger language plpgsql as $$
begin
 if tg_op='INSERT' then new.recorded_transaction:=pg_current_xact_id();
 elsif new.recorded_transaction is distinct from old.recorded_transaction then raise exception 'execution transaction evidence is immutable'; end if;
 return new;
end $$;
create trigger ritual_record_transaction before insert or update on ritual_sessions for each row execute function seal_execution_record_transaction();
create trigger measurement_record_transaction before insert or update on climate_metrics for each row execute function seal_execution_record_transaction();
create or replace function validate_ritual_start_operation() returns trigger language plpgsql as $$
begin
 if not exists(select 1 from ritual_sessions r join season_plans s on s.id=r.season_plan_id
  where r.id=new.session_id and r.starter=new.actor_id and r.result is null
  and r.recorded_transaction=pg_current_xact_id() and s.material_revision=new.approved_revision) then raise exception 'ritual evidence must be in the original session transaction'; end if;
 return new;
end $$;
create or replace function validate_measurement_evidence() returns trigger language plpgsql as $$
begin
 if not exists(select 1 from climate_metrics m join season_plans s on s.id=m.season_plan_id
  join season_plan_target_territories t on t.season_plan_id=s.id
  where m.id=new.metric_id and t.territory=new.territory and s.material_revision=new.target_revision
  and m.assessment_score is not null and m.recorded_transaction=pg_current_xact_id()) then raise exception 'measurement evidence must be in the original observation transaction'; end if;
 return new;
end $$;
