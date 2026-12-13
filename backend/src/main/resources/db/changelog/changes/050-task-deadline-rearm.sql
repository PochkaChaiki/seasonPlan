--liquibase formatted sql
--changeset seasonplan:050-task-deadline-rearm
-- Null means a legacy job has not yet captured its deadline. Seeding reconciles it once.
alter table task_deadline_jobs add column deadline_at timestamptz;
grant update(deadline_at) on task_deadline_jobs to seasonplan_runtime;
