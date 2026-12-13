package com.seasonplan.bootstrap;

import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.reference.api.ReferenceData;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonApprovalEvidence;
import com.seasonplan.season.application.EducationalApprovalConditionPolicy;
import com.seasonplan.season.application.SeasonApprovalEvidenceService;
import com.seasonplan.season.application.port.ApprovalConditionPolicy;
import com.seasonplan.season.application.port.ApprovalEvidenceStore;
import com.seasonplan.season.application.port.CalendarRenewalPolicy;
import com.seasonplan.season.application.port.SeasonPlanRepository;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;

/** Enables the educational evidence fallback only outside production profiles. */
@Configuration
public class ApprovalEvidenceConfiguration {
  @Bean
  SeasonApprovalEvidence seasonApprovalEvidence(
      SeasonPlanRepository plans,
      ApprovalEvidenceStore store,
      CommandTransaction tx,
      ReferenceData reference,
      ObjectProvider<ApprovalConditionPolicy> conditions,
      ObjectProvider<CalendarRenewalPolicy> renewal,
      AuditTrail audit,
      Clock clock,
      Environment environment) {
    return new SeasonApprovalEvidenceService(
        plans,
        store,
        tx,
        reference,
        conditions.getIfAvailable(
            () ->
                environment.acceptsProfiles(Profiles.of("(dev | test) & !prod & !production"))
                    ? new EducationalApprovalConditionPolicy()
                    : null),
        renewal.getIfAvailable(),
        audit,
        clock);
  }
}
