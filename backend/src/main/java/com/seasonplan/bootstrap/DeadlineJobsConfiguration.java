package com.seasonplan.bootstrap;

import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.notification.api.NotificationOutbox;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonQueries;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/** Spring wiring for deadline jobs. */
@Configuration
public class DeadlineJobsConfiguration {
  @Bean
  @ConditionalOnMissingBean(
      com.seasonplan.response.application.port.CorrectionEscalationPolicy.class)
  com.seasonplan.response.application.port.CorrectionEscalationPolicy correctionEscalationPolicy(
      org.springframework.core.env.Environment environment) {
    return environment.acceptsProfiles(
            org.springframework.core.env.Profiles.of("(dev | test) & !prod & !production"))
        ? new com.seasonplan.response.application.EducationalCorrectionEscalationPolicy()
        : new com.seasonplan.response.application.UnavailableCorrectionEscalationPolicy();
  }

  @Bean
  com.seasonplan.response.application.port.CorrectionEscalationJobs correctionEscalationJobs(
      JdbcTemplate jdbc) {
    return new com.seasonplan.response.adapter.out.persistence.JdbcCorrectionEscalationJobs(jdbc);
  }

  @Bean
  com.seasonplan.response.application.CorrectionEscalationService correctionEscalationService(
      com.seasonplan.response.application.port.CorrectionEscalationJobs jobs,
      com.seasonplan.response.application.port.CorrectionActionRepository subjects,
      SeasonQueries seasons,
      CommandTransaction tx,
      NotificationOutbox outbox,
      AuditTrail audit,
      com.seasonplan.response.application.port.CorrectionEscalationPolicy policy,
      Clock clock) {
    return new com.seasonplan.response.application.CorrectionEscalationService(
        jobs, subjects, seasons, tx, outbox, audit, policy, clock);
  }

  @Bean
  @ConditionalOnExpression(
      "${seasonplan.deadline-jobs.correction-enabled:${seasonplan.deadline-jobs.enabled:false}}")
  com.seasonplan.response.adapter.in.scheduling.CorrectionEscalationScheduler
      correctionEscalationScheduler(
          com.seasonplan.response.application.CorrectionEscalationService worker) {
    return new com.seasonplan.response.adapter.in.scheduling.CorrectionEscalationScheduler(worker);
  }

  @Bean
  @ConditionalOnMissingBean(com.seasonplan.work.application.port.TaskDeadlinePolicy.class)
  com.seasonplan.work.application.port.TaskDeadlinePolicy taskDeadlinePolicy(
      org.springframework.core.env.Environment environment,
      com.seasonplan.work.application.port.FairyAssignmentRepository assignments,
      com.seasonplan.work.application.port.ParticipantAccountLink accounts,
      com.seasonplan.identity.api.UserReferenceQueries users) {
    return environment.acceptsProfiles(
            org.springframework.core.env.Profiles.of("(dev | test) & !prod & !production"))
        ? new com.seasonplan.work.application.EducationalTaskDeadlinePolicy(
            assignments, accounts, users, java.time.ZoneId.systemDefault())
        : new com.seasonplan.work.application.UnavailableTaskDeadlinePolicy();
  }

  @Bean
  com.seasonplan.work.application.port.TaskDeadlineJobs taskDeadlineJobs(JdbcTemplate jdbc) {
    return new com.seasonplan.work.adapter.out.persistence.JdbcTaskDeadlineJobs(jdbc);
  }

  @Bean
  com.seasonplan.work.application.TaskDeadlineService taskDeadlineService(
      com.seasonplan.work.application.port.TaskDeadlineJobs jobs,
      com.seasonplan.work.application.port.MagicTaskRepository subjects,
      SeasonQueries seasons,
      CommandTransaction tx,
      NotificationOutbox outbox,
      AuditTrail audit,
      com.seasonplan.work.application.port.TaskDeadlinePolicy policy,
      Clock clock) {
    return new com.seasonplan.work.application.TaskDeadlineService(
        jobs, subjects, seasons, tx, outbox, audit, policy, clock);
  }

  @Bean
  @ConditionalOnExpression(
      "${seasonplan.deadline-jobs.task-enabled:${seasonplan.deadline-jobs.enabled:false}}")
  com.seasonplan.work.adapter.in.scheduling.TaskDeadlineScheduler taskDeadlineScheduler(
      com.seasonplan.work.application.TaskDeadlineService worker) {
    return new com.seasonplan.work.adapter.in.scheduling.TaskDeadlineScheduler(worker);
  }
}
