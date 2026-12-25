package com.seasonplan.bootstrap;

import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.work.api.ParticipantProfiles;
import com.seasonplan.work.application.ParticipantProfileService;
import com.seasonplan.work.application.port.FairyAssignmentRepository;
import com.seasonplan.work.application.port.ParticipantAccountLink;
import com.seasonplan.work.application.port.ParticipantProfileRepository;
import com.seasonplan.work.application.port.ParticipantProvisionPolicy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the participant profile command and query paths. */
@Configuration
public class ParticipantProfileConfiguration {
  @Bean
  ParticipantProfiles participantProfiles(
      ParticipantProfileRepository profiles,
      ParticipantAccountLink accounts,
      FairyAssignmentRepository assignments,
      ParticipantProvisionPolicy policy,
      CommandTransaction transactions) {
    return new ParticipantProfileService(profiles, accounts, assignments, policy, transactions);
  }
}
