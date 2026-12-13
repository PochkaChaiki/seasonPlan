package com.seasonplan.bootstrap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.monitoring.api.MetricIngestion;
import com.seasonplan.pollen.adapter.out.persistence.JdbcPollenDemandReceipts;
import com.seasonplan.pollen.api.*;
import com.seasonplan.pollen.application.*;
import com.seasonplan.pollen.application.port.*;
import com.seasonplan.reporting.api.ApprovedReportEvidence;
import com.seasonplan.response.api.ResponseQueries;
import com.seasonplan.ritual.api.RitualQueries;
import com.seasonplan.season.adapter.out.persistence.JdbcOperationalSeasonReceipts;
import com.seasonplan.season.api.*;
import com.seasonplan.season.application.OperationalSeasonControlService;
import com.seasonplan.season.application.port.*;
import com.seasonplan.workflows.application.*;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration(proxyBeanMethods = false)
class OperationalControlConfiguration {
  @Bean
  PollenResources pollenResources(
      PollenService pollen,
      JdbcTemplate jdbc,
      ObjectMapper json,
      SeasonQueries seasons,
      ApprovedReportEvidence reports,
      ObjectProvider<PollenDemandPolicy> demand,
      ObjectProvider<PollenAmendmentPolicy> amendment,
      CommandTransaction transactions,
      AuditTrail audit,
      Clock clock,
      org.springframework.core.env.Environment environment) {
    return new PollenResourcesService(
        pollen,
        new JdbcPollenDemandReceipts(jdbc, json),
        new ArchivedPollenDemandHistory(seasons, reports)::archivedUsage,
        demand.getIfAvailable(() -> demandFallback(environment)),
        amendment.getIfAvailable(() -> amendmentFallback(environment)),
        seasons,
        transactions,
        audit,
        clock);
  }

  static PollenDemandPolicy demandFallback(org.springframework.core.env.Environment environment) {
    if (environment.acceptsProfiles(
        org.springframework.core.env.Profiles.of("(dev | test) & !prod & !production")))
      return new EducationalPollenDemandPolicy();
    return (input, actor) -> {
      throw new PollenPolicyUnavailableException("pollen-demand-v1");
    };
  }

  static PollenAmendmentPolicy amendmentFallback(
      org.springframework.core.env.Environment environment) {
    if (environment.acceptsProfiles(
        org.springframework.core.env.Profiles.of("(dev | test) & !prod & !production")))
      return new EducationalPollenAmendmentPolicy();
    return (command, plan, reservation, capability, actor) -> {
      throw new PollenPolicyUnavailableException("pollen-amendment-policy-v1");
    };
  }

  @Bean
  OperationalSeasonControl operationalSeasonControl(
      SeasonPlanRepository plans,
      JdbcTemplate jdbc,
      ObjectMapper json,
      MetricIngestion metrics,
      ResponseQueries response,
      RitualQueries rituals,
      PollenResources pollen,
      CommandTransaction transactions,
      ObjectProvider<OperationalSeasonPolicy> policy,
      AuditTrail audit,
      Clock clock) {
    return new OperationalSeasonControlService(
        plans,
        new JdbcOperationalSeasonReceipts(jdbc, json),
        transactions,
        new OperationalSeasonEvidenceSource(metrics, response, rituals, pollen)::inspect,
        policy.getIfAvailable(
            () ->
                (command, plan, evidence, actor, now, stabilization) -> {
                  throw new OperationalPolicyUnavailableException("season-operational-control-v1");
                }),
        audit,
        clock);
  }
}
