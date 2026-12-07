--liquibase formatted sql

--changeset seasonplan:029-measurement-evidence
-- Null assessment is historical educational scoring, not retroactively approved policy evidence.
alter table climate_metrics add column assessment_score numeric;
alter table climate_metrics add column assessment_deviating boolean;
alter table climate_metrics add column assessment_critical boolean;
alter table climate_metrics add constraint climate_assessment_complete check (
 (assessment_score is null and assessment_deviating is null and assessment_critical is null) or
 (assessment_score is not null and assessment_score >= 0 and assessment_deviating is not null and assessment_critical is not null and (not assessment_critical or assessment_deviating)));
create table measurement_evidence (
 metric_id uuid primary key references climate_metrics(id) on delete restrict,
 territory text not null check(length(trim(territory)) > 0),
 source_version text not null check(length(trim(source_version)) > 0),
 received_at timestamptz not null,
 actor_id text not null check(length(trim(actor_id)) > 0),
 target_revision bigint not null check(target_revision >= 0),
 rule_version text not null check(length(trim(rule_version)) > 0),
 policy_version text not null check(length(trim(policy_version)) > 0 and policy_version <> 'UNAVAILABLE')
);
grant select, insert on measurement_evidence to seasonplan_runtime;

--changeset seasonplan:029-measurement-evidence-guards splitStatements:false
create function validate_measurement_evidence() returns trigger language plpgsql as $$
begin
 if not exists(select 1 from climate_metrics m join season_plans s on s.id=m.season_plan_id
  join season_plan_target_territories t on t.season_plan_id=s.id
  where m.id=new.metric_id and t.territory=new.territory and s.material_revision=new.target_revision
  and m.assessment_score is not null) then raise exception 'measurement evidence must match current plan territory and target revision'; end if;
 return new;
end $$;
create trigger measurement_evidence_validate before insert on measurement_evidence for each row execute function validate_measurement_evidence();
create trigger measurement_evidence_immutable before update or delete on measurement_evidence for each row execute function protect_work_participation();
create trigger measurement_evidence_no_truncate before truncate on measurement_evidence for each statement execute function protect_work_participation();
