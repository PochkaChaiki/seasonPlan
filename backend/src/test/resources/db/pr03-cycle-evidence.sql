-- Each row's xmin belongs to the actual scheduler's claim or outcome transaction.
create table pr03_cycle_evidence (
    job_id uuid not null,
    token uuid not null,
    phase text not null,
    cursor_value text not null,
    primary key (job_id, token, phase)
);
grant select on pr03_cycle_evidence to seasonplan_runtime;

create function pr03_record_cycle() returns trigger
language plpgsql security definer set search_path = pg_catalog, public as $$
begin
    if new.claim_token is not null and new.claim_token is distinct from old.claim_token then
        insert into public.pr03_cycle_evidence values (new.id, new.claim_token, 'claim', new.cursor);
    elsif old.claim_token is not null and new.claim_token is null then
        insert into public.pr03_cycle_evidence values (new.id, old.claim_token,
            case when new.last_error is null then 'complete' else 'fail' end, new.cursor);
    end if;
    return new;
end;
$$;

create trigger pr03_cycle
    after update on metric_import_jobs for each row execute function pr03_record_cycle();
