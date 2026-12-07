package com.seasonplan.season.application;

import com.seasonplan.audit.api.*;
import com.seasonplan.identity.api.*;
import com.seasonplan.season.api.*;
import com.seasonplan.season.application.port.EmergencyRestrictionPolicy;
import com.seasonplan.season.domain.SeasonPlanStatus;

public final class EmergencyRestrictionService implements EmergencyRestrictions {
    private final EmergencyRestrictionPolicy policy;
    private final AuditTrail audit;
    public EmergencyRestrictionService(EmergencyRestrictionPolicy policy, AuditTrail audit) { this.policy = policy; this.audit = audit; }

    @Override public void requireAllowed(SeasonFacts season, Attempt attempt, java.util.Set<ActorRole> roles, String actorId) {
        if (season.status() != SeasonPlanStatus.EMERGENCY) return;
        var decision = policy.decide(season, attempt, roles, actorId);
        if (decision == null) throw new OperationalPolicyUnavailableException("season-emergency-restrictions-v1");
        if (!decision.allowed()) throw new AccessDeniedForRoleException("Operation blocked in EMERGENCY");
        audit.append(season.id(), AuditAction.EMERGENCY_OPERATION_AUTHORIZED, actorId,
                attempt.operation() + " subject=" + attempt.subjectId() + " policy=" + decision.policyVersion() + " evidence=" + decision.rationale());
    }
}
