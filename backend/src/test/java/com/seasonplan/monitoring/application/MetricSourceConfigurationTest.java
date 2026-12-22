package com.seasonplan.monitoring.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seasonplan.bootstrap.MetricSourceConfiguration;
import com.seasonplan.monitoring.adapter.in.scheduling.MetricImportScheduler;
import com.seasonplan.monitoring.adapter.out.http.RestMetricSourceClient;
import com.seasonplan.monitoring.application.port.MetricSourceClient;
import com.seasonplan.monitoring.application.port.MetricSourcePolicy;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class MetricSourceConfigurationTest {
  @Test
  void configuredHttpsClientAndApprovedSystemPolicyAreActuallyWired() {
    var policy = mock(MetricSourcePolicy.class);
    when(policy.version()).thenReturn("approved-test-source-v1");
    new ApplicationContextRunner()
        .withUserConfiguration(MetricSourceConfiguration.class)
        .withPropertyValues(
            "seasonplan.metric-source.base-url=https://localhost:1",
            "seasonplan.metric-source.api-key=test-key")
        .withBean(MetricSourcePolicy.class, () -> policy)
        .withBean(
            org.springframework.jdbc.core.JdbcTemplate.class,
            () -> mock(org.springframework.jdbc.core.JdbcTemplate.class))
        .withBean(
            com.fasterxml.jackson.databind.ObjectMapper.class,
            () -> new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules())
        .withBean(java.time.Clock.class, java.time.Clock::systemUTC)
        .withBean(
            com.seasonplan.monitoring.api.MetricIngestion.class,
            () -> mock(com.seasonplan.monitoring.api.MetricIngestion.class))
        .withBean(
            com.seasonplan.season.api.CommandTransaction.class,
            () -> mock(com.seasonplan.season.api.CommandTransaction.class))
        .withBean(
            com.seasonplan.audit.api.AuditTrail.class,
            () -> mock(com.seasonplan.audit.api.AuditTrail.class))
        .run(
            context -> {
              assertThat(context)
                  .hasNotFailed()
                  .hasSingleBean(MetricImportService.class)
                  .hasSingleBean(MetricImportScheduler.class);
              assertThat(context.getBean(MetricSourceClient.class))
                  .isInstanceOf(RestMetricSourceClient.class);
              assertThat(context.getBean(MetricSourcePolicy.class)).isSameAs(policy);
              assertThat(context).hasBean("provisionMetricSource");
              verifyNoInteractions(policy);
            });
  }
}
