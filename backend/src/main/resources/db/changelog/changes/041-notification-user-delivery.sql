--liquibase formatted sql

--changeset seasonplan:041-notification-user-delivery
create index user_roles_role_account_idx on user_roles(role, user_id);

create table notification_recipient_resolutions (
    event_id varchar(200) not null references notification_outbox(event_id),
    intent varchar(200) not null,
    channels text[] not null check (cardinality(channels) between 1 and 2 and channels <@ array['IN_APP','EMAIL']),
    status varchar(20) not null default 'PENDING' check (status in ('PENDING','RESOLVED','EXPIRED')),
    attempts integer not null default 0 check (attempts >= 0),
    next_attempt_at timestamptz not null,
    expires_at timestamptz not null check (next_attempt_at <= expires_at),
    resolved_at timestamptz,
    check ((status = 'RESOLVED') = (resolved_at is not null)),
    primary key (event_id, intent)
);
create index notification_resolution_due_idx on notification_recipient_resolutions(next_attempt_at, event_id, intent)
    where status = 'PENDING';
create index notification_resolution_expiry_idx on notification_recipient_resolutions(expires_at)
    where status = 'PENDING';

create table notification_user_deliveries (
    event_id varchar(200) not null references notification_outbox(event_id),
    recipient uuid not null references users(id),
    channel varchar(20) not null check (channel in ('IN_APP','EMAIL')),
    status varchar(20) not null default 'PENDING' check (status in ('PENDING','DELIVERED','EXPIRED')),
    attempts integer not null default 0 check (attempts >= 0),
    next_attempt_at timestamptz not null,
    expires_at timestamptz not null check (next_attempt_at <= expires_at),
    delivered_at timestamptz,
    check ((status = 'DELIVERED') = (delivered_at is not null)),
    primary key (event_id, recipient, channel)
);
create index notification_user_delivery_due_idx on notification_user_deliveries(next_attempt_at, event_id, recipient, channel)
    where status = 'PENDING';
create index notification_user_delivery_expiry_idx on notification_user_deliveries(expires_at)
    where status = 'PENDING';

-- Keep legacy evidence unchanged. Carry forward only verified UUID delivery identities and pending logical intents.
insert into notification_user_deliveries(event_id, recipient, channel, status, attempts, next_attempt_at, expires_at, delivered_at)
select d.event_id, u.id, d.channel, d.status, d.attempts, d.next_attempt_at, d.expires_at, d.delivered_at
from notification_outbox_deliveries d join users u on u.id::text = d.recipient;
insert into notification_recipient_resolutions(event_id, intent, channels, attempts, next_attempt_at, expires_at)
select d.event_id, d.recipient, array_agg(d.channel::text order by d.channel), min(d.attempts), min(d.next_attempt_at), min(d.expires_at)
from notification_outbox_deliveries d left join users u on u.id::text = d.recipient
where d.status = 'PENDING' and u.id is null
 group by d.event_id, d.recipient;

revoke insert, update, delete on notification_outbox_deliveries from seasonplan_runtime;
revoke update, delete on notification_outbox, notification_inbox from seasonplan_runtime;
grant select, insert on notification_recipient_resolutions, notification_user_deliveries to seasonplan_runtime;
grant update(status, attempts, next_attempt_at, resolved_at) on notification_recipient_resolutions to seasonplan_runtime;
grant update(status, attempts, next_attempt_at, delivered_at) on notification_user_deliveries to seasonplan_runtime;

--changeset seasonplan:041-notification-inbox-user-guard splitStatements:false
create function require_notification_inbox_delivery() returns trigger language plpgsql as $$
begin
    if not exists (select 1 from notification_user_deliveries d
        join notification_outbox e on e.event_id = d.event_id
        join users u on u.id = d.recipient
        where d.event_id = new.event_id and d.recipient = new.recipient::uuid and d.channel = 'IN_APP'
          and u.enabled and u.id::text = new.recipient and e.season_plan_id = new.season_plan_id
          and e.event_type = new.event_type and e.message = new.message and e.occurred_at = new.occurred_at) then
        raise exception 'inbox row must match an active user and its in-app event';
    end if;
    return new;
end $$;
create trigger notification_inbox_user_guard before insert on notification_inbox
for each row execute function require_notification_inbox_delivery();
