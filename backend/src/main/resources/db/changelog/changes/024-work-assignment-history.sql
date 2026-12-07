--liquibase formatted sql

--changeset seasonplan:024-work-assignment-history splitStatements:false
create function protect_confirmed_assignment_deletion() returns trigger language plpgsql as $$
begin
    if old.status <> 'PROPOSED' or old.confirmed_at is not null then
        raise exception 'historical participation cannot be deleted';
    end if;
    return old;
end $$;
create trigger confirmed_assignment_no_delete before delete on fairy_assignments
for each row execute function protect_confirmed_assignment_deletion();
create trigger assignment_history_no_truncate before truncate on fairy_assignments
for each statement execute function protect_work_participation();
