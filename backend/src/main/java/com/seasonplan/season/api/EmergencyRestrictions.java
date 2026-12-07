package com.seasonplan.season.api;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.season.domain.SeasonPlanStatus;
import java.util.UUID;

/** Called by the operation owner inside the locked command transaction, before a side effect. */
@FunctionalInterface
public interface EmergencyRestrictions {
    enum Operation { RITUAL_PROTOCOL_EVENT, POLLEN_REQUEST, POLLEN_CONFIRM, POLLEN_REJECT, POLLEN_AMEND, TASK_START, TASK_COMPLETE }
    record Attempt(Operation operation, UUID subjectId, String detail) { }
    static EmergencyRestrictions unconfigured() {
        return (season, attempt, roles, actor) -> {
            if (season.status() == SeasonPlanStatus.EMERGENCY)
                throw new OperationalPolicyUnavailableException("season-emergency-restrictions-v1");
        };
    }
    void requireAllowed(SeasonFacts season, Attempt attempt, java.util.Set<ActorRole> roles, String actorId);
}
