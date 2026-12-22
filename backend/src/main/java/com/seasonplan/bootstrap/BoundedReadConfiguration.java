package com.seasonplan.bootstrap;

import com.seasonplan.identity.api.UserReferenceQueries;
import com.seasonplan.monitoring.api.MetricHistoryQueries;
import com.seasonplan.pollen.api.LocalPollenQueries;
import com.seasonplan.reporting.api.ReportHistoryQueries;
import com.seasonplan.reporting.application.ReportHistoryService;
import com.seasonplan.reporting.application.port.ReportHistoryRepository;
import com.seasonplan.response.api.IncidentQueries;
import com.seasonplan.season.api.SeasonBrowseQueries;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.work.api.WorkQueries;
import com.seasonplan.work.api.WorkTaskQueries;
import com.seasonplan.work.application.WorkTaskQueryService;
import com.seasonplan.work.application.port.ParticipantAccountLink;
import com.seasonplan.work.application.port.TaskPageRepository;
import com.seasonplan.workflows.application.SeasonDashboard;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Spring wiring for bounded read. */
@Configuration(proxyBeanMethods = false)
public class BoundedReadConfiguration {
  @Bean
  WorkTaskQueries workTaskQueries(
      WorkQueries work,
      SeasonQueries seasons,
      TaskPageRepository tasks,
      SeasonBrowseQueries browse,
      ParticipantAccountLink accounts,
      UserReferenceQueries users) {
    return new WorkTaskQueryService(work, seasons, tasks, browse, accounts, users);
  }

  @Bean
  ReportHistoryQueries reportHistoryQueries(
      SeasonBrowseQueries seasons, ReportHistoryRepository reports) {
    return new ReportHistoryService(seasons, reports);
  }

  @Bean
  SeasonDashboard seasonDashboard(
      SeasonBrowseQueries seasons,
      LocalPollenQueries pollen,
      IncidentQueries incidents,
      WorkTaskQueries tasks,
      MetricHistoryQueries metrics,
      PlatformTransactionManager transactions) {
    var queries = SeasonDashboard.compose(seasons, pollen, incidents, tasks, metrics);
    var read = new TransactionTemplate(transactions);
    read.setReadOnly(true);
    read.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    return (id, incidentPage, taskPage) ->
        read.execute(status -> queries.get(id, incidentPage, taskPage));
  }
}
