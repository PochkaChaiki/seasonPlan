--liquibase formatted sql

--changeset seasonplan:036-season-edit-version
alter table season_plans add column edit_version uuid not null default gen_random_uuid();
grant select (edit_version), insert (edit_version), update (edit_version) on season_plans to seasonplan_runtime;
