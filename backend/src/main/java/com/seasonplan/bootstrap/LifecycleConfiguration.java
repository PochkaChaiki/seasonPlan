package com.seasonplan.bootstrap;

import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.monitoring.application.MonitoringService;
import com.seasonplan.monitoring.application.PinnedMetricRuleProvider;
import com.seasonplan.monitoring.application.port.ClimateMetricRepository;
import com.seasonplan.notification.adapter.out.persistence.JdbcNotificationOutbox;
import com.seasonplan.notification.api.NotificationOutbox;
import com.seasonplan.pollen.application.PollenService;
import com.seasonplan.pollen.application.port.PollenTreeClient;
import com.seasonplan.reference.adapter.out.configuration.ConfiguredExecutionRules;
import com.seasonplan.reference.adapter.out.fake.AllowingNaturalCalendarClient;
import com.seasonplan.reference.api.CalendarRequest;
import com.seasonplan.reference.api.NaturalCalendarValidation;
import com.seasonplan.reference.api.ReferenceUnavailableException;
import com.seasonplan.reference.application.CalendarValidationService;
import com.seasonplan.reference.application.port.NaturalCalendarClient;
import com.seasonplan.response.adapter.out.configuration.ConfiguredIncidentRuleProvider;
import com.seasonplan.response.application.IncidentResponseService;
import com.seasonplan.response.application.port.CorrectionActionRepository;
import com.seasonplan.response.application.port.MagicIncidentRepository;
import com.seasonplan.ritual.api.RitualReadinessChecker;
import com.seasonplan.ritual.application.RitualService;
import com.seasonplan.ritual.application.port.RitualSessionRepository;
import com.seasonplan.season.adapter.out.persistence.JdbcCommandTransaction;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.season.application.SeasonPlanService;
import com.seasonplan.season.application.SeasonQueryService;
import com.seasonplan.season.application.port.SeasonPlanRepository;
import com.seasonplan.work.application.MagicTaskService;
import com.seasonplan.work.application.port.FairyAssignmentRepository;
import com.seasonplan.work.application.port.MagicTaskRepository;
import com.seasonplan.workflows.application.ComputedRitualReadinessChecker;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/** Spring wiring for lifecycle. */
@Configuration
public class LifecycleConfiguration {
  @Bean
  ConfiguredExecutionRules executionRules(
      org.springframework.core.env.Environment environment,
      ObjectProvider<com.seasonplan.reference.application.port.SeasonalCatalogPolicy> catalog) {
    var policy =
        catalog.getIfAvailable(
            () ->
                educationalProfile(environment)
                    ? new com.seasonplan.reference.adapter.out.fake
                        .EducationalSeasonalCatalogPolicy()
                    : null);
    return new ConfiguredExecutionRules(environment, policy);
  }

  @Bean
  DeploymentExecutionRules deploymentExecutionRules(
      ConfiguredExecutionRules rules, ConfiguredIncidentRuleProvider incidents) {
    return new DeploymentExecutionRules(rules, incidents);
  }

  @Bean
  NaturalCalendarValidation naturalCalendarValidation(NaturalCalendarClient client) {
    return new CalendarValidationService(client);
  }

  @Bean
  SeasonQueries seasonQueries(SeasonPlanRepository plans) {
    return new SeasonQueryService(plans);
  }

  @Bean
  PinnedMetricRuleProvider metricRuleProvider(SeasonQueries seasons) {
    return new PinnedMetricRuleProvider(seasons);
  }

  @Bean
  ConfiguredIncidentRuleProvider incidentRuleProvider(
      org.springframework.core.env.Environment environment) {
    return new ConfiguredIncidentRuleProvider(environment);
  }

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  @Bean
  NaturalCalendarClient naturalCalendarService(
      org.springframework.core.env.Environment environment,
      ObjectProvider<com.seasonplan.reference.api.ReferenceData> reference) {
    if (!requiresCalendarReceipt(environment)) {
      return naturalCalendarService(environment);
    }
    return new NaturalCalendarClient() {
      @Override
      public NaturalCalendarValidation.Preview preview(CalendarRequest request) {
        String origin = environment.getProperty("seasonplan.calendar.base-url");
        if (origin == null || origin.isBlank()) {
          throw new ReferenceUnavailableException("calendar-provider");
        }
        return reference.getObject().preview(request);
      }

      @Override
      public java.util.List<String> validate(CalendarRequest request) {
        return assess(request).findings();
      }

      @Override
      public NaturalCalendarValidation.Assessment assess(CalendarRequest request) {
        var receipt = reference.getObject().evaluate(request);
        return new NaturalCalendarValidation.Assessment(receipt.evidence().findings(), receipt);
      }
    };
  }

  // Compatibility entry point for existing configuration tests and embedding callers.
  NaturalCalendarClient naturalCalendarService(
      org.springframework.core.env.Environment environment) {
    if (educationalProfile(environment)) {
      return new AllowingNaturalCalendarClient();
    }
    return plan -> java.util.List.of("natural calendar validation is unavailable");
  }

  private static boolean educationalProfile(org.springframework.core.env.Environment environment) {
    return environment.acceptsProfiles(
        org.springframework.core.env.Profiles.of("(dev | test) & !prod & !production"));
  }

  private static boolean requiresCalendarReceipt(org.springframework.core.env.Environment env) {
    return !educationalProfile(env) || env.getProperty("seasonplan.calendar.base-url") != null;
  }

  @Bean
  com.seasonplan.season.api.SeasonCalendarStatus seasonCalendarStatus(
      SeasonPlanRepository plans,
      ObjectProvider<com.seasonplan.reference.api.ReferenceData> reference,
      org.springframework.core.env.Environment environment,
      com.seasonplan.season.application.port.ApprovalEvidenceStore approvalEvidence) {
    return new com.seasonplan.season.application.SeasonCalendarEvidence(
        plans,
        reference::getObject,
        requiresCalendarReceipt(environment),
        !educationalProfile(environment),
        approvalEvidence);
  }

  @Bean
  com.seasonplan.season.api.SeasonPlanning seasonPlanning(
      SeasonPlanService owner, SeasonQueries queries) {
    return new com.seasonplan.season.application.SeasonPlanningFacade(owner, queries);
  }

  @Bean
  com.seasonplan.work.api.WorkPreparation workPreparation(
      MagicTaskService owner, com.seasonplan.work.api.WorkQueries queries) {
    return new com.seasonplan.work.application.WorkPreparationFacade(owner, queries);
  }

  @Bean
  com.seasonplan.pollen.api.PollenOperations pollenOperations(PollenService owner) {
    return new com.seasonplan.pollen.application.PollenOperationsFacade(owner);
  }

  @Bean
  SeasonPlanService seasonPlanService(
      SeasonPlanRepository plans,
      com.seasonplan.season.api.ResourceEvidenceSource resources,
      AuditTrail auditLogService,
      CommandTransaction transactions,
      ObjectProvider<NotificationOutbox> outbox,
      NaturalCalendarValidation naturalCalendarService,
      DeploymentExecutionRules executionRules,
      com.seasonplan.season.api.SeasonReadiness readiness,
      ObjectProvider<com.seasonplan.season.application.port.SeasonWindowConflictPolicy> conflicts,
      ObjectProvider<com.seasonplan.season.application.port.LegacyScheduleMapping> mapping,
      ObjectProvider<com.seasonplan.season.application.port.SeasonTemplatePolicy> templates,
      org.springframework.core.env.Environment environment,
      Clock clock) {
    boolean educational = educationalProfile(environment);
    var conflictPolicy =
        conflicts.getIfAvailable(
            () ->
                educational
                    ? new com.seasonplan.season.adapter.out.fake
                        .EducationalSeasonWindowConflictPolicy()
                    : null);
    return new SeasonPlanService(
        plans,
        resources,
        auditLogService,
        transactions,
        event -> outbox.getObject().enqueue(event),
        naturalCalendarService,
        clock,
        executionRules::snapshot,
        readiness,
        conflictPolicy,
        mapping.getIfAvailable(),
        templates.getIfAvailable(),
        educational,
        requiresCalendarReceipt(environment));
  }

  @Bean
  com.seasonplan.work.api.WorkQueries workQueries(
      MagicTaskRepository tasks, FairyAssignmentRepository assignments) {
    return new com.seasonplan.work.application.WorkQueryService(tasks, assignments);
  }

  @Bean
  com.seasonplan.response.api.ResponseQueries responseQueries(
      MagicIncidentRepository incidents, CorrectionActionRepository actions) {
    return new com.seasonplan.response.application.ResponseQueryService(incidents, actions);
  }

  @Bean
  com.seasonplan.ritual.api.RitualQueries ritualQueries(RitualSessionRepository rituals) {
    return new com.seasonplan.ritual.application.RitualQueryService(rituals);
  }

  @Bean
  com.seasonplan.monitoring.api.MetricQueries metricQueries(ClimateMetricRepository metrics) {
    return new com.seasonplan.monitoring.application.MetricQueryService(metrics);
  }

  @Bean
  com.seasonplan.season.api.ResourceEvidenceSource resourceEvidenceSource(
      com.seasonplan.pollen.api.PollenOperations pollen) {
    return new com.seasonplan.workflows.application.PollenResourceEvidenceSource(pollen);
  }

  @Bean
  com.seasonplan.ritual.api.ReadinessEvaluation readinessEvaluation() {
    return new com.seasonplan.ritual.domain.RitualReadinessPolicy();
  }

  @Bean
  ComputedRitualReadinessChecker ritualReadinessChecker(
      SeasonQueries seasons,
      com.seasonplan.work.api.WorkQueries work,
      com.seasonplan.pollen.api.PollenOperations pollen,
      com.seasonplan.response.api.ResponseQueries response,
      com.seasonplan.ritual.api.ReadinessEvaluation evaluation,
      com.seasonplan.season.api.SeasonCalendarStatus calendar,
      com.seasonplan.season.api.SeasonApprovalEvidence approvalEvidence) {
    return new ComputedRitualReadinessChecker(
        seasons, work, pollen, response, evaluation, calendar, approvalEvidence::validConditions);
  }

  @Bean
  com.seasonplan.season.api.SeasonLifecycle seasonLifecycle(
      SeasonPlanRepository plans, CommandTransaction transactions, AuditTrail audit, Clock clock) {
    return new com.seasonplan.season.application.SeasonLifecycleService(
        plans, transactions, audit, clock);
  }

  @Bean
  @org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
  com.seasonplan.ritual.application.port.RitualAuthority ritualAuthority(
      org.springframework.core.env.Environment environment) {
    return educationalProfile(environment)
        ? new com.seasonplan.ritual.adapter.out.fake.EducationalRitualAuthority()
        : new com.seasonplan.ritual.application.UnavailableRitualAuthority();
  }

  @Bean
  com.seasonplan.ritual.api.RitualCommands ritualCommands(
      RitualService engine,
      com.seasonplan.ritual.application.port.RitualStartRepository starts,
      SeasonQueries seasons,
      CommandTransaction transactions,
      com.seasonplan.ritual.application.port.RitualAuthority authority,
      com.seasonplan.season.api.SeasonApprovalEvidence approvals) {
    return new com.seasonplan.ritual.application.RitualCommandService(
        engine, starts, seasons, transactions, authority, approvals);
  }

  @Bean
  RitualService ritualService(
      SeasonQueries seasons,
      com.seasonplan.season.api.SeasonLifecycle lifecycle,
      RitualSessionRepository sessions,
      com.seasonplan.response.api.ResponseQueries response,
      RitualReadinessChecker readiness,
      CommandTransaction transactions,
      AuditTrail audit,
      Clock clock,
      com.seasonplan.season.api.EmergencyRestrictions restrictions) {
    return new RitualService(
        seasons,
        lifecycle,
        sessions,
        response,
        readiness,
        transactions,
        audit,
        clock,
        restrictions);
  }

  @Bean
  com.seasonplan.response.api.MetricReactions metricReactions(
      MagicIncidentRepository incidents,
      CorrectionActionRepository actions,
      com.seasonplan.season.api.SeasonLifecycle lifecycle,
      CommandTransaction transactions,
      JdbcNotificationOutbox outbox,
      AuditTrail audit,
      Clock clock) {
    return new com.seasonplan.response.application.MetricReactionService(
        incidents, actions, lifecycle, transactions, outbox, audit, clock);
  }

  @Bean
  @org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
  com.seasonplan.monitoring.application.port.MetricAssessmentPolicy metricAssessmentPolicy(
      org.springframework.core.env.Environment environment) {
    return environment.acceptsProfiles(
            org.springframework.core.env.Profiles.of("(dev | test) & !prod & !production"))
        ? new com.seasonplan.monitoring.application.EducationalMetricAssessmentPolicy()
        : new com.seasonplan.monitoring.application.UnavailableMetricAssessmentPolicy();
  }

  @Bean
  com.seasonplan.monitoring.api.MetricIngestion metricIngestion(
      SeasonQueries seasons,
      ClimateMetricRepository metrics,
      com.seasonplan.monitoring.application.port.MeasurementEvidenceRepository evidence,
      com.seasonplan.response.api.MetricReactions reactions,
      CommandTransaction tx,
      AuditTrail audit,
      Clock clock,
      com.seasonplan.monitoring.application.port.MetricAssessmentPolicy policy) {
    return new com.seasonplan.monitoring.application.MetricIngestionService(
        seasons, metrics, evidence, reactions, tx, audit, clock, policy);
  }

  @Bean
  MonitoringService monitoringService(
      SeasonQueries seasons,
      ClimateMetricRepository metrics,
      PinnedMetricRuleProvider rules,
      com.seasonplan.response.api.MetricReactions reactions,
      CommandTransaction transactions,
      AuditTrail audit,
      Clock clock) {
    return new MonitoringService(seasons, metrics, rules, reactions, transactions, audit, clock);
  }

  @Bean
  @org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
  com.seasonplan.response.application.port.ResponseOperationPolicy responseOperationPolicy(
      org.springframework.core.env.Environment environment, ConfiguredIncidentRuleProvider rules) {
    if (!environment.acceptsProfiles(
        org.springframework.core.env.Profiles.of("(dev | test) & !prod & !production"))) {
      return new com.seasonplan.response.application.UnavailableResponsePolicy();
    }
    com.seasonplan.response.application.port.IncidentRuleProvider classification =
        environment.getProperty("seasonplan.incident-rules.version") == null
            ? type -> com.seasonplan.response.domain.MagicIncident.Severity.MEDIUM
            : rules;
    return new com.seasonplan.response.application.EducationalResponsePolicy(classification);
  }

  @Bean
  com.seasonplan.response.api.ResponseCommands responseCommands(
      IncidentResponseService owner,
      SeasonQueries seasons,
      com.seasonplan.response.api.ResponseQueries queries,
      com.seasonplan.response.application.port.ResponseHistoryRepository history,
      CommandTransaction tx,
      com.seasonplan.response.application.port.ResponseOperationPolicy policy,
      Clock clock) {
    return new com.seasonplan.response.application.ResponseCommandService(
        owner, seasons, queries, history, tx, policy, clock);
  }

  @Bean
  IncidentResponseService incidentResponseService(
      SeasonQueries seasons,
      com.seasonplan.season.api.SeasonLifecycle lifecycle,
      MagicIncidentRepository incidents,
      CorrectionActionRepository actions,
      ConfiguredIncidentRuleProvider rules,
      JdbcNotificationOutbox outbox,
      CommandTransaction transactions,
      AuditTrail audit,
      Clock clock) {
    return new IncidentResponseService(
        seasons, lifecycle, incidents, actions, rules, transactions, outbox, audit, clock);
  }

  @Bean
  CommandTransaction commandTransaction(JdbcTemplate jdbc, PlatformTransactionManager manager) {
    return new JdbcCommandTransaction(jdbc, manager);
  }

  @Bean
  com.seasonplan.pollen.application.port.PollenIntentRepository pollenIntents(
      JdbcTemplate jdbc, com.fasterxml.jackson.databind.ObjectMapper mapper) {
    return new com.seasonplan.pollen.adapter.out.persistence.JdbcPollenIntentRepository(
        jdbc, mapper);
  }

  @Bean
  com.seasonplan.pollen.application.port.RemoteCommandBoundary pollenCommandBoundary() {
    return new com.seasonplan.pollen.adapter.out.persistence.SpringRemoteCommandBoundary();
  }

  @Bean
  com.seasonplan.season.api.EmergencyRestrictions emergencyRestrictions(
      ObjectProvider<com.seasonplan.season.application.port.EmergencyRestrictionPolicy> policy,
      AuditTrail audit) {
    return new com.seasonplan.season.application.EmergencyRestrictionService(
        policy.getIfAvailable(
            () ->
                (season, attempt, role, actor) -> {
                  throw new com.seasonplan.season.api.OperationalPolicyUnavailableException(
                      "season-emergency-restrictions-v1");
                }),
        audit);
  }

  @Bean
  PollenService pollenService(
      SeasonQueries seasons,
      PollenTreeClient client,
      @org.springframework.beans.factory.annotation.Qualifier("pollenConsumptionOutbox")
          ObjectProvider<NotificationOutbox> outbox,
      CommandTransaction transactions,
      AuditTrail auditLogService,
      Clock clock,
      com.seasonplan.pollen.application.port.PollenIntentRepository intents,
      com.seasonplan.pollen.application.port.RemoteCommandBoundary boundary,
      ObjectProvider<com.seasonplan.pollen.application.port.PollenConsumptionWarningPolicy>
          warnings,
      ObjectProvider<com.seasonplan.season.api.ReservationRejection> rejections,
      com.seasonplan.season.api.EmergencyRestrictions restrictions,
      org.springframework.core.env.Environment environment) {
    // Reservations do not depend on UC-4 delivery. Consumption resolves the outbox before spending.
    var warningPolicy =
        warnings.getIfAvailable(
            () -> {
              if (environment.acceptsProfiles(
                  org.springframework.core.env.Profiles.of("(dev | test) & !prod & !production"))) {
                return new com.seasonplan.pollen.adapter.out.fake.EducationalPollenWarningPolicy();
              }
              return new com.seasonplan.pollen.application.port.PollenConsumptionWarningPolicy() {
                public String version() {
                  throw new com.seasonplan.pollen.api.PollenPolicyUnavailableException(
                      "pollen-consumption-warning-v1");
                }

                public java.util.List<Notice> warnings(
                    String version, com.seasonplan.pollen.domain.PollenUsage usage) {
                  throw new com.seasonplan.pollen.api.PollenPolicyUnavailableException(
                      "pollen-consumption-warning-v1");
                }
              };
            });
    return new PollenService(
        seasons,
        client,
        outbox::getObject,
        transactions,
        auditLogService,
        clock,
        intents,
        boundary,
        warningPolicy,
        restrictions,
        evidence -> rejections.getObject().returnForRejection(evidence));
  }

  @Bean
  com.seasonplan.work.api.AssignmentParticipation assignmentParticipation(
      MagicTaskRepository tasks,
      FairyAssignmentRepository assignments,
      com.seasonplan.work.application.port.ParticipantAccountLink accounts,
      SeasonQueries seasons,
      AuditTrail audit,
      CommandTransaction transactions,
      Clock clock,
      com.seasonplan.work.api.ParticipantQueries participants) {
    return new com.seasonplan.work.application.AssignmentParticipationService(
        tasks, assignments, accounts, seasons, audit, transactions, clock, participants);
  }

  @Bean
  com.seasonplan.work.application.AssignmentConfirmationNotices assignmentConfirmationNotices(
      com.seasonplan.work.application.port.ParticipantAccountLink accounts,
      NotificationOutbox outbox) {
    return new com.seasonplan.work.application.AssignmentConfirmationNotices(accounts, outbox);
  }

  @Bean
  com.seasonplan.work.api.AssignmentReplanning assignmentReplanning(
      MagicTaskRepository tasks,
      FairyAssignmentRepository assignments,
      com.seasonplan.work.application.port.AssignmentReplacementRepository replacements,
      com.seasonplan.work.api.ParticipantQueries participants,
      SeasonQueries seasons,
      AuditTrail audit,
      CommandTransaction transactions,
      Clock clock,
      com.seasonplan.work.application.port.AssignmentReplacementPolicy policy,
      com.seasonplan.work.application.AssignmentConfirmationNotices notices) {
    return new com.seasonplan.work.application.AssignmentReplanningService(
        tasks,
        assignments,
        replacements,
        participants,
        seasons,
        audit,
        transactions,
        clock,
        policy,
        notices);
  }

  @Bean
  com.seasonplan.work.api.WorkExecution workExecution(
      MagicTaskRepository tasks,
      FairyAssignmentRepository assignments,
      com.seasonplan.work.application.port.WorkExecutionRepository events,
      SeasonQueries seasons,
      AuditTrail audit,
      CommandTransaction transactions,
      Clock clock,
      com.seasonplan.work.application.port.WorkExecutionPolicy policy,
      com.seasonplan.season.api.EmergencyRestrictions restrictions) {
    return new com.seasonplan.work.application.WorkExecutionService(
        tasks, assignments, events, seasons, audit, transactions, clock, policy, restrictions);
  }

  @Bean
  @org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
  com.seasonplan.work.application.port.AssignmentReplacementPolicy assignmentReplacementPolicy() {
    return new com.seasonplan.work.application.UnavailableAssignmentReplacementPolicy();
  }

  @Bean
  @org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
  com.seasonplan.work.application.port.WorkExecutionPolicy workExecutionPolicy(
      org.springframework.core.env.Environment environment,
      com.seasonplan.work.application.port.ParticipantAccountLink accounts,
      FairyAssignmentRepository assignments) {
    if (environment.acceptsProfiles(
        org.springframework.core.env.Profiles.of("(dev | test) & !prod & !production"))) {
      return new com.seasonplan.work.application.EducationalWorkExecutionPolicy(
          accounts, assignments);
    }
    return new com.seasonplan.work.application.UnavailableWorkExecutionPolicy();
  }

  @Bean
  @org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
  com.seasonplan.work.application.port.ParticipantProvisionPolicy participantProvisionPolicy(
      org.springframework.core.env.Environment environment) {
    if (environment.acceptsProfiles(
        org.springframework.core.env.Profiles.of("(dev | test) & !prod & !production"))) {
      return new com.seasonplan.work.application.EducationalParticipantProvisionPolicy();
    }
    return new com.seasonplan.work.application.UnavailableParticipantProvisionPolicy();
  }

  @Bean
  com.seasonplan.work.api.ParticipantProvisioning participantProvisioning(
      com.seasonplan.work.application.port.ParticipantProvisionRepository repository,
      CommandTransaction transactions,
      Clock clock,
      com.seasonplan.work.application.port.ParticipantProvisionPolicy policy,
      AuditTrail audit,
      FairyAssignmentRepository assignments) {
    return new com.seasonplan.work.application.ParticipantProvisionService(
        repository, transactions, clock, policy, audit, assignments);
  }

  @Bean
  MagicTaskService magicTaskService(
      MagicTaskRepository tasks,
      FairyAssignmentRepository assignments,
      SeasonQueries seasons,
      AuditTrail auditLogService,
      CommandTransaction transactions,
      Clock clock,
      com.seasonplan.season.api.EmergencyRestrictions restrictions,
      com.seasonplan.work.application.AssignmentConfirmationNotices notices,
      com.seasonplan.work.api.ParticipantQueries participants) {
    return new MagicTaskService(
        tasks,
        assignments,
        seasons,
        auditLogService,
        transactions,
        clock,
        restrictions,
        notices,
        participants);
  }
}
