package com.seasonplan.response.domain;

import com.seasonplan.response.api.ResponseCommands.*;
import com.seasonplan.shared.domain.DomainValidationException;
import java.util.*;

public final class ResponseCommandRules {
  private ResponseCommandRules() {}

  public static void requireReplay(Change prior, Command command, String actor) {
    if (!prior.command().equals(command) || !prior.actorId().equals(actor))
      reject("response operation replay conflicts");
  }

  public static MagicIncident incident(Command command, List<MagicIncident> incidents) {
    return incidents.stream()
        .filter(
            i -> i.id().equals(command.incidentId()) && i.seasonPlanId().equals(command.planId()))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("incident does not belong to this plan"));
  }

  public static void requireAction(Command command, List<CorrectionAction> actions) {
    if (actions.stream()
        .noneMatch(
            a -> a.id().equals(command.actionId()) && a.seasonPlanId().equals(command.planId())))
      reject("correction does not belong to this plan");
  }

  public static MagicIncident annotate(MagicIncident original, String cause, String consequences) {
    return new MagicIncident(
        original.id(),
        original.seasonPlanId(),
        original.type(),
        original.severity(),
        original.status(),
        cause,
        consequences,
        original.openedBy(),
        original.openedAt());
  }

  private static void reject(String message) {
    throw new DomainValidationException(Map.of("response", List.of(message)));
  }
}
