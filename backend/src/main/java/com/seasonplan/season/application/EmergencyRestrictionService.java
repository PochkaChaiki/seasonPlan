package com.seasonplan.season.application;

import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.season.api.EmergencyRestrictions;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.application.port.EmergencyRestrictionPolicy;

/** Coordinates emergency restriction operations. */
public final class EmergencyRestrictionService implements EmergencyRestrictions {
  private final EmergencyRestrictionPolicy policy;
  private final AuditTrail audit;

  /** Creates an emergency restriction service from the supplied policy and audit. */
  public EmergencyRestrictionService(EmergencyRestrictionPolicy policy, AuditTrail audit) {
    this.policy = policy;
    this.audit = audit;
  }

  @Override
  public void requireAllowed(
      SeasonFacts season, Attempt attempt, java.util.Set<ActorRole> roles, String actorId) {}
}
