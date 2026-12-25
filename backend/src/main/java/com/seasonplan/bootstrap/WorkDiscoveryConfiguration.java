package com.seasonplan.bootstrap;

import com.seasonplan.identity.api.UserReferenceQueries;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.work.api.WorkDiscovery;
import com.seasonplan.work.application.WorkDiscoveryService;
import com.seasonplan.work.application.port.OpenTaskPageRepository;
import com.seasonplan.work.application.port.ParticipantAccountLink;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Spring wiring for scoped work discovery. */
@Configuration(proxyBeanMethods = false)
public class WorkDiscoveryConfiguration {
  @Bean
  WorkDiscovery workDiscovery(
      UserReferenceQueries users,
      ParticipantAccountLink accounts,
      OpenTaskPageRepository tasks,
      SeasonQueries seasons) {
    return new WorkDiscoveryService(users, accounts, tasks, seasons);
  }
}
