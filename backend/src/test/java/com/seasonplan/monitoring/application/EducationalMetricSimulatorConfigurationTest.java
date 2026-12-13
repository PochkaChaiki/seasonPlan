package com.seasonplan.monitoring.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.bootstrap.*;
import com.seasonplan.monitoring.adapter.out.fake.EducationalMetricSimulator;
import com.seasonplan.monitoring.api.MetricIngestion;
import com.seasonplan.monitoring.application.port.*;
import com.seasonplan.season.api.*;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class EducationalMetricSimulatorConfigurationTest {
  private ApplicationContextRunner context() {
    return new ApplicationContextRunner()
        .withUserConfiguration(
            MetricSourceConfiguration.class, EducationalMetricSimulatorConfiguration.class)
        .withPropertyValues(
            "spring.profiles.active=dev", "seasonplan.metric-source.base-url=https://localhost:1")
        .withBean(
            org.springframework.jdbc.core.JdbcTemplate.class,
            () -> mock(org.springframework.jdbc.core.JdbcTemplate.class))
        .withBean(Clock.class, Clock::systemUTC)
        .withBean(SeasonQueries.class, () -> mock(SeasonQueries.class))
        .withBean(MetricIngestion.class, () -> mock(MetricIngestion.class))
        .withBean(CommandTransaction.class, () -> mock(CommandTransaction.class))
        .withBean(AuditTrail.class, () -> mock(AuditTrail.class));
  }

  @Test
  void devDoesNotWireRealSourceWhenSimulatorDisabled() {
    context().run(c -> assertThat(c).hasNotFailed().doesNotHaveBean(MetricSourceClient.class));
  }

  @Test
  void devOptInWiresOnlySimulatorAndProvisionsConfiguredJob() {
    context()
        .withPropertyValues(
            "seasonplan.metric-simulator.enabled=true",
            "seasonplan.metric-simulator.plan-id=e818e84b-05df-4d53-a7b9-bc0e8e78ec8d",
            "seasonplan.metric-simulator.territory=north")
        .run(
            c -> {
              assertThat(c)
                  .hasNotFailed()
                  .hasSingleBean(MetricSourceClient.class)
                  .hasSingleBean(MetricSourcePolicy.class)
                  .hasSingleBean(MetricImportService.class);
              assertThat(c.getBean(MetricSourceClient.class))
                  .isInstanceOf(EducationalMetricSimulator.class);
              assertThat(c).hasSingleBean(ApplicationRunner.class);
            });
  }
}
