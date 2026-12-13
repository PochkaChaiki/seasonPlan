package com.seasonplan.ritual.domain;

import com.seasonplan.ritual.api.RitualCommands.Started;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.shared.domain.DomainValidationException;
import java.util.*;

public final class RitualLaunchRules {
  private RitualLaunchRules() {}

  public static void requireCurrent(SeasonFacts plan, RitualSession session, Started receipt) {
    if (!receipt.session().id().equals(session.id())
        || !receipt.request().planId().equals(plan.id())
        || receipt.approvedRevision() != plan.materialRevision())
      throw new DomainValidationException(
          Map.of("sanction", List.of("current revision-bound launch evidence required")));
  }

  public static com.seasonplan.season.api.SeasonApprovalEvidence.LaunchSanction
      requireChiefSanction(
          Optional<com.seasonplan.season.api.SeasonApprovalEvidence.LaunchSanction> sanction) {
    return sanction.orElseThrow(
        () ->
            new DomainValidationException(
                Map.of("sanction", List.of("current unused Chief Keeper sanction required"))));
  }

  public static void requireRevision(SeasonFacts plan, long revision) {
    if (revision != plan.materialRevision())
      throw new DomainValidationException(
          Map.of("sanction", List.of("launch sanction revision is stale")));
  }
}
