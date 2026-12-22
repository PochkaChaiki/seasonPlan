package com.seasonplan.season.domain;

import com.seasonplan.season.api.OperationalPolicyUnavailableException;
import com.seasonplan.season.api.OperationalSeasonControl.Command;
import com.seasonplan.season.api.OperationalSeasonControl.Evidence;
import com.seasonplan.season.api.OperationalSeasonControl.Incident;
import com.seasonplan.season.api.OperationalSeasonControl.Kind;
import com.seasonplan.season.api.OperationalSeasonControl.Receipt;
import com.seasonplan.season.api.OperationalSeasonControl.ReceiptPhase;
import com.seasonplan.shared.domain.DomainValidationException;
import java.util.List;
import java.util.Map;

/** Business constraints for operational season. */
public final class OperationalSeasonRules {
  private OperationalSeasonRules() {}

  /** Checks the state before allowing the operation. */
  public static void requireState(Kind command, SeasonPlanStatus status) {
    reject(
        "status",
        "legacy operational state transitions are unavailable; handle "
            + "incidents and correction actions directly");
  }

  /** Checks the evidence before allowing the operation. */
  public static void requireEvidence(
      Command command, SeasonPlanStatus state, Evidence evidence, Receipt stabilization) {
    if (command.kind() != Kind.STABILIZE
        && evidence.incidents().stream().anyMatch(Incident::critical)) {
      reject("incidents", "unresolved critical incidents block this operation");
    }
    if (command.stabilizationId() != null) {
      if (stabilization == null
          || stabilization.command().kind() != Kind.STABILIZE
          || !stabilization.command().planId().equals(command.planId())
          || !stabilization.resultingVersion().equals(command.editVersion())
          || stabilization.after() != ReceiptPhase.valueOf(state.name())
          || !stabilization.evidence().equals(evidence)) {
        reject(
            "stabilizationId",
            "current owner evidence does not match the referenced stabilization");
      }
    }
    if (command.kind() == Kind.RECOVER_TO_ACTIVE || command.kind() == Kind.RECOVER_TO_CORRECTION) {
      if (evidence.rituals().stream().noneMatch(r -> "SUCCESS".equals(r.outcome()))
          || runningRitual(evidence)) {
        reject(
            "ritual",
            "recovery into operational work requires prior successful "
                + "activation evidence and no running ritual");
      }
    }
    if (command.kind() == Kind.CANCEL) {
      if (runningRitual(evidence)) {
        reject("ritual", "running ritual prevents cancellation");
      }
      if (evidence.resourceClearance() == null) {
        throw new OperationalPolicyUnavailableException("pollen-cancellation-clearance-v1");
      }
      if (!evidence.resourceClearance().clear()) {
        reject("pollen", "outstanding pollen obligations block cancellation");
      }
    }
  }

  private static boolean runningRitual(Evidence evidence) {
    return evidence.rituals().stream().anyMatch(r -> r.endedAt() == null);
  }

  /** Rejects the operational season. */
  public static void reject(String field, String message) {
    throw new DomainValidationException(Map.of(field, List.of(message)));
  }
}
