package com.seasonplan.bootstrap;

import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.reference.api.ReferenceData;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonApprovalEvidence;
import com.seasonplan.season.application.SeasonApprovalEvidenceService;
import com.seasonplan.season.application.port.ApprovalConditionPolicy;
import com.seasonplan.season.application.port.ApprovalEvidenceStore;
import com.seasonplan.season.application.port.CalendarRenewalPolicy;
import com.seasonplan.season.application.port.SeasonPlanRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class ApprovalEvidenceConfiguration {
    @Bean
    SeasonApprovalEvidence seasonApprovalEvidence(SeasonPlanRepository plans, ApprovalEvidenceStore store, CommandTransaction tx,
                                                  ReferenceData reference, ObjectProvider<ApprovalConditionPolicy> conditions,
                                                  ObjectProvider<CalendarRenewalPolicy> renewal, AuditTrail audit, Clock clock) {
        return new SeasonApprovalEvidenceService(plans, store, tx, reference, conditions.getIfAvailable(), renewal.getIfAvailable(), audit, clock);
    }
}
