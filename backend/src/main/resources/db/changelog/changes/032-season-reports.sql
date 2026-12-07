--liquibase formatted sql

--changeset seasonplan:032-season-reports
create table season_report_versions (
 id uuid not null,
 season_plan_id uuid not null references season_plans(id) on delete restrict,
 version integer not null check(version>0),
 title text not null check(length(trim(title))>0),
 status text not null check(status in ('DRAFT','APPROVED')),
 season_type text not null,
 payload jsonb not null,
 primary key(id,status), unique(season_plan_id,version,status),
 check(jsonb_typeof(payload)='object'),
 check(jsonb_exists_all(payload,array['id','seasonPlanId','version','title','status','snapshot','blockers','createdBy','createdAt'])),
 check(jsonb_exists_all(payload->'snapshot',array['seasonType','catalogVersion','territories','phenomena','targets','tasks','metrics','incidents','actions','rituals','pollen','materialRevision'])),
 check((payload->>'id'=id::text and payload->>'seasonPlanId'=season_plan_id::text) is true),
 check(((payload->>'version')::integer=version and payload->>'status'=status and payload->>'title'=title) is true),
 check((payload->'snapshot'->>'seasonType'=season_type) is true),
 check(payload->>'createdBy' is not null and payload->>'createdAt' is not null),
 check(status<>'APPROVED' or (payload->>'approvedBy' is not null and payload->>'approvedAt' is not null and payload->'blockers'='[]'::jsonb))
);
grant select,insert on season_report_versions to seasonplan_runtime;

--changeset seasonplan:032-season-report-guards splitStatements:false
create function validate_season_report() returns trigger language plpgsql as $$
declare draft jsonb;
begin
 if new.status='APPROVED' then
  select payload into draft from season_report_versions where id=new.id and status='DRAFT' and season_plan_id=new.season_plan_id and version=new.version;
  if draft is null or (new.payload-'status'-'approvedBy'-'approvedAt') is distinct from (draft-'status'-'approvedBy'-'approvedAt') then raise exception 'approval requires unchanged stored draft'; end if;
  if exists(select 1 from season_report_versions where season_plan_id=new.season_plan_id and version>new.version) then raise exception 'only latest draft can be approved'; end if;
 end if;
 return new;
end $$;
create trigger season_report_validate before insert on season_report_versions for each row execute function validate_season_report();
create trigger season_report_immutable before update or delete on season_report_versions for each row execute function protect_work_participation();
create trigger season_report_no_truncate before truncate on season_report_versions for each statement execute function protect_work_participation();
