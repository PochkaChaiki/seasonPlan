package com.seasonplan.bootstrap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.monitoring.adapter.in.scheduling.MetricImportScheduler;
import com.seasonplan.monitoring.adapter.out.http.RestMetricSourceClient;
import com.seasonplan.monitoring.adapter.out.persistence.JdbcMetricImportJobs;
import com.seasonplan.monitoring.api.MetricIngestion;
import com.seasonplan.monitoring.application.MetricImportService;
import com.seasonplan.monitoring.application.UnavailableMetricSourcePolicy;
import com.seasonplan.monitoring.application.port.MetricImportJobs;
import com.seasonplan.monitoring.application.port.MetricSourceClient;
import com.seasonplan.monitoring.application.port.MetricSourcePolicy;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.shared.http.TrustedJsonClient;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

/** Spring wiring for metric source. */
@Configuration
@Profile("!dev")
@ConditionalOnProperty(name = "seasonplan.metric-source.base-url")
public class MetricSourceConfiguration {
  @Bean
  @ConditionalOnMissingBean(MetricSourcePolicy.class)
  MetricSourcePolicy metricSourcePolicy() {
    return new UnavailableMetricSourcePolicy();
  }

  @Bean
  MetricImportJobs metricImportJobs(JdbcTemplate jdbc) {
    return new JdbcMetricImportJobs(jdbc);
  }

  @Bean
  MetricSourceClient metricSourceClient(Environment env, ObjectMapper json) {
    return new RestMetricSourceClient(
        new TrustedJsonClient(
            URI.create(env.getRequiredProperty("seasonplan.metric-source.base-url")),
            env.getRequiredProperty("seasonplan.metric-source.api-key"),
            Duration.ofMillis(
                env.getProperty("seasonplan.metric-source.timeout-ms", Long.class, 3000L)),
            env.getProperty("seasonplan.metric-source.max-body-bytes", Integer.class, 262144),
            json));
  }

  @Bean
  MetricImportService metricImportService(
      MetricImportJobs jobs,
      MetricSourceClient source,
      MetricIngestion ingestion,
      CommandTransaction tx,
      AuditTrail audit,
      MetricSourcePolicy policy,
      Clock clock) {
    return new MetricImportService(jobs, source, ingestion, tx, audit, policy, clock);
  }

  @Bean
  MetricImportScheduler metricImportScheduler(MetricImportService worker) {
    return new MetricImportScheduler(worker);
  }

  @Bean
  org.springframework.boot.ApplicationRunner provisionMetricSource(
      MetricImportJobs jobs, Environment env, Clock clock) {
    return args -> {
      UUID plan = UUID.fromString(env.getRequiredProperty("seasonplan.metric-source.plan-id"));
      String source = env.getRequiredProperty("seasonplan.metric-source.name");
      UUID job =
          UUID.nameUUIDFromBytes(
              ("metric-source:" + plan + ":" + source)
                  .getBytes(java.nio.charset.StandardCharsets.UTF_8));
      jobs.ensure(
          job,
          plan,
          source,
          env.getProperty("seasonplan.metric-source.poll-seconds", Integer.class, 60),
          env.getProperty("seasonplan.metric-source.batch-limit", Integer.class, 100),
          clock.instant());
    };
  }
}
