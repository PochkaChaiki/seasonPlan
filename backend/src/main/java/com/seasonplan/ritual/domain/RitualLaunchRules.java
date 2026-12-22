package com.seasonplan.ritual.domain;

import com.seasonplan.ritual.api.RitualCommands.Started;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.shared.domain.DomainValidationException;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Business constraints for ritual launch. */
public final class RitualLaunchRules {
  private RitualLaunchRules() {}

  /** Checks the current before allowing the operation. */
  public static void requireCurrent(SeasonFacts plan, RitualSession session, Started receipt) {
    if (!receipt.session().id().equals(session.id())
        || !receipt.request().planId().equals(plan.id())
        || receipt.approvedRevision() != plan.materialRevision()) {
      throw new DomainValidationException(
          Map.of("sanction", List.of("current revision-bound launch evidence required")));
    }
  }

  /** Checks chief sanction and returns the launch sanction. */
  public static com.seasonplan.season.api.SeasonApprovalEvidence.LaunchSanction
      requireChiefSanction(
          Optional<com.seasonplan.season.api.SeasonApprovalEvidence.LaunchSanction> sanction) {
    return sanction.orElseThrow(
        () ->
            new DomainValidationException(
                Map.of("sanction", List.of("current unused Chief Keeper sanction required"))));
  }

  /** Rejects a missing or invalid revision. */
  public static void requireRevision(SeasonFacts plan, long revision) {
    if (revision != plan.materialRevision()) {
      throw new DomainValidationException(
          Map.of("sanction", List.of("launch sanction revision is stale")));
    }
  }
}
