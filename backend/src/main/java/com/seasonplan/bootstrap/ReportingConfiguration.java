package com.seasonplan.bootstrap;

import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.reporting.api.CatalogVersionProvider;
import com.seasonplan.reporting.api.RequiredTaskResults;
import com.seasonplan.reporting.api.SeasonReporting;
import com.seasonplan.reporting.application.SeasonReportService;
import com.seasonplan.reporting.application.SeasonReportingService;
import com.seasonplan.reporting.application.UnavailableReportPolicies;
import com.seasonplan.reporting.application.port.ComparisonPolicy;
import com.seasonplan.reporting.application.port.KpiPolicy;
import com.seasonplan.reporting.application.port.ReportSequencingPolicy;
import com.seasonplan.reporting.application.port.SeasonReportExporter;
import com.seasonplan.reporting.application.port.SeasonReportRepository;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonLifecycle;
import com.seasonplan.season.api.SeasonQueries;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Spring wiring for reporting. */
@Configuration
public class ReportingConfiguration {
  @Bean
  com.seasonplan.reporting.adapter.out.serialization.SeasonReportJson seasonReportJson() {
    return new com.seasonplan.reporting.adapter.out.serialization.SeasonReportJson();
  }

  @Bean
  @ConditionalOnMissingBean(KpiPolicy.class)
  KpiPolicy reportKpiPolicy() {
    return new KpiPolicy() {
      public String version() {
        return new UnavailableReportPolicies().version();
      }

      public com.seasonplan.reporting.domain.SeasonReport.Kpis calculate(
          com.seasonplan.reporting.domain.SeasonReport.Snapshot snapshot) {
        throw new com.seasonplan.reporting.api.ReportPolicyUnavailableException();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(ComparisonPolicy.class)
  ComparisonPolicy reportComparisonPolicy() {
    return new ComparisonPolicy() {
      public String version() {
        return new UnavailableReportPolicies().version();
      }

      public java.util.List<com.seasonplan.reporting.domain.SeasonReport> select(
          com.seasonplan.reporting.domain.SeasonReport current,
          java.util.List<com.seasonplan.reporting.domain.SeasonReport> candidates) {
        throw new com.seasonplan.reporting.api.ReportPolicyUnavailableException();
      }
    };
  }

  @Bean
  @ConditionalOnMissingBean(ReportSequencingPolicy.class)
  ReportSequencingPolicy reportSequencingPolicy(
      org.springframework.core.env.Environment environment) {
    boolean educational =
        environment.acceptsProfiles(
            org.springframework.core.env.Profiles.of("(dev | test) & !prod & !production"));
    return educational
        ? new com.seasonplan.reporting.adapter.out.fake.EducationalReportSequencingPolicy()
        : new UnavailableReportPolicies();
  }

  @Bean
  SeasonReportExporter reportExporter() {
    return new com.seasonplan.reporting.adapter.out.export.SnapshotReportExporter();
  }

  @Bean
  com.seasonplan.workflows.application.ReportSourceAdapters reportSources(
      com.seasonplan.work.api.WorkTaskQueries work,
      com.seasonplan.work.api.WorkQueries assignments,
      SeasonQueries seasons) {
    return new com.seasonplan.workflows.application.ReportSourceAdapters(
        work, assignments, seasons);
  }

  @Bean
  SeasonReportService reportOwner(
      SeasonQueries seasons,
      SeasonLifecycle lifecycle,
      RequiredTaskResults tasks,
      com.seasonplan.ritual.api.RitualQueries rituals,
      com.seasonplan.monitoring.api.MetricQueries metrics,
      com.seasonplan.response.api.ResponseQueries response,
      com.seasonplan.pollen.api.PollenOperations pollen,
      SeasonReportRepository reports,
      CatalogVersionProvider catalog,
      SeasonReportExporter exporter,
      CommandTransaction tx,
      AuditTrail audit,
      java.time.Clock clock) {
    return new SeasonReportService(
        seasons, lifecycle, tasks, rituals, metrics, response, pollen, reports, catalog, exporter,
        tx, audit, clock);
  }

  @Bean
  com.seasonplan.reporting.api.ApprovedReportEvidence approvedReportEvidence(
      SeasonReportRepository reports) {
    return reports::latestApproved;
  }

  @Bean
  SeasonReporting seasonReporting(
      SeasonReportService owner,
      SeasonReportRepository reports,
      SeasonQueries seasons,
      CommandTransaction tx,
      AuditTrail audit,
      java.time.Clock clock,
      KpiPolicy kpi,
      ComparisonPolicy comparison,
      ReportSequencingPolicy sequencing,
      SeasonReportExporter exporter) {
    return new SeasonReportingService(
        owner, reports, seasons, tx, audit, clock, kpi, comparison, sequencing, exporter);
  }
}
