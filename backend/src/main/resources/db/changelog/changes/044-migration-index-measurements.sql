--liquibase formatted sql

--changeset seasonplan:044-migration-index-measurements
alter table climate_metrics drop constraint climate_metrics_canonical_check;
alter table climate_metrics add constraint climate_metrics_canonical_check check ((
    canonical is null or (
        canonical and season_plan_id is not null and source_event_id is not null
        and btrim(source_event_id) <> '' and target_value is not null and tolerance > 0
        and btrim(source) <> '' and (
            (metric_key = 'temperature' and unit = 'CELSIUS') or
            (metric_key = 'humidity' and unit = 'PERCENT') or
            (metric_key = 'pollen_density' and unit = 'G_PER_M3') or
            (metric_key = 'migration_index' and unit = 'INDEX' and assessment_score is not null)
        )
    )
) is true);
