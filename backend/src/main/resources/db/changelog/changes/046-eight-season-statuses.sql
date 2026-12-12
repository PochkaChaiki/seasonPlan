--liquibase formatted sql

--changeset seasonplan:046-eight-season-statuses
--preconditions onFail:HALT onError:HALT
--precondition-sql-check expectedResult:0 select count(*) from season_plans where status in ('CORRECTION','EMERGENCY','CANCELLED')
alter table season_plans drop constraint season_plans_status_check;
alter table season_plans add constraint season_plans_status_check check (
    status in ('DRAFT','SUBMITTED','VERIFIED','APPROVED','RITUAL_READY','ACTIVE','COMPLETED','ARCHIVED')
);
