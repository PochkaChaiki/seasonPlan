--liquibase formatted sql

--changeset seasonplan:049-educational-pollen-tree-state
-- Temporary provider-owned simulator storage. No application receipt or plan foreign key is authority.
create table educational_pollen_tree_state (
    id smallint primary key check (id = 1),
    state jsonb not null check (jsonb_typeof(state) = 'object')
);
revoke all on educational_pollen_tree_state from public, seasonplan_runtime;
grant select, insert, update on educational_pollen_tree_state to seasonplan_runtime;
