--liquibase formatted sql

--changeset seasonplan:028-ritual-protocol-actor
-- Historical actor attribution remains unknown. Existing append-only triggers protect this field too.
alter table ritual_session_events add column actor_id text check (actor_id is null or length(trim(actor_id)) > 0);
