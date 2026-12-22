package com.seasonplan.bootstrap;

import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.monitoring.adapter.in.scheduling.MetricImportScheduler;
import com.seasonplan.monitoring.adapter.out.fake.EducationalMetricSimulator;
import com.seasonplan.monitoring.adapter.out.persistence.JdbcMetricImportJobs;
import com.seasonplan.monitoring.api.MetricIngestion;
import com.seasonplan.monitoring.application.MetricImportService;
import com.seasonplan.monitoring.application.port.MetricImportJobs;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonQueries;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.UUID;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

/** Deterministic metric simulator configuration for the educational profile. */
@Configuration
@Profile("dev")
@ConditionalOnProperty(name = "seasonplan.metric-simulator.enabled", havingValue = "true")
public class EducationalMetricSimulatorConfiguration {
  @Bean
  EducationalMetricSimulator educationalMetricSimulator(
      Environment env, SeasonQueries seasons, Clock clock) {
    return new EducationalMetricSimulator(
        UUID.fromString(env.getRequiredProperty("seasonplan.metric-simulator.plan-id")),
        env.getRequiredProperty("seasonplan.metric-simulator.territory"),
        env.getProperty("seasonplan.metric-simulator.poll-seconds", Integer.class, 60),
        seasons,
        clock);
  }

  @Bean
  MetricImportJobs simulatorMetricImportJobs(JdbcTemplate jdbc) {
    return new JdbcMetricImportJobs(jdbc);
  }

  @Bean
  MetricImportService simulatorMetricImportService(
      MetricImportJobs jobs,
      EducationalMetricSimulator simulator,
      MetricIngestion ingestion,
      CommandTransaction tx,
      AuditTrail audit,
      Clock clock) {
    return new MetricImportService(jobs, simulator, ingestion, tx, audit, simulator, clock);
  }

  @Bean
  MetricImportScheduler simulatorMetricImportScheduler(MetricImportService worker) {
    return new MetricImportScheduler(worker);
  }

  @Bean
  ApplicationRunner provisionSimulatorMetricSource(
      MetricImportJobs jobs, Environment env, Clock clock, EducationalMetricSimulator simulator) {
    return args -> {
      UUID plan = UUID.fromString(env.getRequiredProperty("seasonplan.metric-simulator.plan-id"));
      String source = EducationalMetricSimulator.SOURCE;
      UUID id =
          UUID.nameUUIDFromBytes(
              ("metric-source:" + plan + ":" + source).getBytes(StandardCharsets.UTF_8));
      jobs.ensure(
          id,
          plan,
          source,
          env.getProperty("seasonplan.metric-simulator.poll-seconds", Integer.class, 60),
          1,
          clock.instant());
    };
  }
}
