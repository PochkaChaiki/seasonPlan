package com.seasonplan.season.domain;

import com.seasonplan.season.api.OperationalPolicyUnavailableException;
import com.seasonplan.season.api.OperationalSeasonControl.*;
import com.seasonplan.shared.domain.DomainValidationException;
import java.util.*;
import static com.seasonplan.season.domain.SeasonPlanStatus.*;

public final class OperationalSeasonRules {
    private OperationalSeasonRules() { }

    public static void requireState(Kind command, SeasonPlanStatus status) {
        boolean allowed = switch (command) {
            case ENTER_CORRECTION -> status == ACTIVE;
            case RECOVER_TO_CORRECTION, RECOVER_TO_ACTIVE -> status == EMERGENCY;
            case STABILIZE -> status == CORRECTION || status == EMERGENCY;
            case RESUME -> status == CORRECTION;
            case CANCEL -> status.canTransitionTo(CANCELLED);
        };
        if (!allowed) reject("status", "operation is not allowed in " + status);
    }

    public static void requireEvidence(Command command, SeasonPlanStatus state, Evidence evidence, Receipt stabilization) {
        if (command.kind() != Kind.STABILIZE && evidence.incidents().stream().anyMatch(Incident::critical))
            reject("incidents", "unresolved critical incidents block this operation");
        if (command.stabilizationId() != null) {
            if (stabilization == null || stabilization.command().kind() != Kind.STABILIZE
                    || !stabilization.command().planId().equals(command.planId())
                    || !stabilization.resultingVersion().equals(command.editVersion()) || stabilization.after() != state
                    || !stabilization.evidence().equals(evidence))
                reject("stabilizationId", "current owner evidence does not match the referenced stabilization");
        }
        if (command.kind() == Kind.RECOVER_TO_ACTIVE || command.kind() == Kind.RECOVER_TO_CORRECTION) {
            if (evidence.rituals().stream().noneMatch(r -> "SUCCESS".equals(r.outcome())) || runningRitual(evidence))
                reject("ritual", "recovery into operational work requires prior successful activation evidence and no running ritual");
        }
        if (command.kind() == Kind.CANCEL) {
            if (runningRitual(evidence)) reject("ritual", "running ritual prevents cancellation");
            if (evidence.resourceClearance() == null) throw new OperationalPolicyUnavailableException("pollen-cancellation-clearance-v1");
            if (!evidence.resourceClearance().clear()) reject("pollen", "outstanding pollen obligations block cancellation");
        }
    }

    private static boolean runningRitual(Evidence evidence) { return evidence.rituals().stream().anyMatch(r -> r.endedAt() == null); }
    public static void reject(String field, String message) { throw new DomainValidationException(Map.of(field, List.of(message))); }
}
