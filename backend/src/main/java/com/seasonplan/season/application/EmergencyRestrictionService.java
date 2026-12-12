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

    }
}
