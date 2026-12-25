package com.seasonplan.bootstrap;

import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.ResourceEvidenceSource;
import com.seasonplan.season.api.SeasonDraftDeletion;
import com.seasonplan.season.application.SeasonDraftDeletionService;
import com.seasonplan.season.application.port.SeasonDraftDeletionStore;
import com.seasonplan.season.application.port.SeasonPlanRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires draft deletion with the same production and development safeguards. */
@Configuration
public class DraftDeletionConfiguration {
  @Bean
  SeasonDraftDeletion seasonDraftDeletion(
      CommandTransaction transactions,
      SeasonPlanRepository plans,
      SeasonDraftDeletionStore deletion,
      ResourceEvidenceSource resources,
      AuditTrail audit) {
    return new SeasonDraftDeletionService(transactions, plans, deletion, resources, audit);
  }
}
