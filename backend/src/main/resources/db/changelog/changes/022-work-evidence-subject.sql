--liquibase formatted sql

--changeset seasonplan:022-work-evidence-subject splitStatements:false
create or replace function protect_assignment_confirmation() returns trigger language plpgsql as $$
begin
    if new.magic_task_id is distinct from old.magic_task_id
       or (old.status = 'CONFIRMED' and new.status not in ('CONFIRMED','SUPERSEDED'))
       or (old.status = 'CONFIRMED' and (new.fairy_id is distinct from old.fairy_id
           or new.role is distinct from old.role or new.talent is distinct from old.talent))
       or (old.confirmed_at is not null and new.confirmed_at is distinct from old.confirmed_at)
       or (old.status = 'SUPERSEDED' and new is distinct from old) then
        raise exception 'assignment history is immutable';
    end if;
    return new;
end $$;
create function validate_work_confirmation() returns trigger language plpgsql as $$
begin
    if not exists(select 1 from fairy_assignments a join work_participant_accounts l on l.participant_id = a.fairy_id
        where a.id = new.assignment_id and l.account_id::text = new.actor_id
        and a.status = 'CONFIRMED' and a.confirmed_at = new.confirmed_at) then
        raise exception 'confirmation does not match linked participant and assignment';
    end if;
    return new;
end $$;
create trigger work_confirmation_validate before insert on work_participation_confirmations
for each row execute function validate_work_confirmation();
