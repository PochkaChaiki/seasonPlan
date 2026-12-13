package com.seasonplan.work.domain;

import com.seasonplan.shared.domain.*;
import com.seasonplan.work.api.ParticipantFacts;
import java.util.*;

public final class ParticipantRules {
  private ParticipantRules() {}

  public static void requireValid(ParticipantFacts facts) {
    if (facts.id() == null
        || facts.id().isBlank()
        || facts.id().length() > 120
        || facts.displayName() == null
        || facts.displayName().isBlank()
        || facts.talents().stream().anyMatch(t -> t.isBlank() || t.length() > 120)
        || facts.availability().stream()
            .anyMatch(w -> w.start() == null || w.end() == null || !w.start().isBefore(w.end())))
      reject("participant", "invalid participant facts");
  }

  public static void requireAvailable(ParticipantFacts participant, MagicTask task) {
    if (!participant.talents().contains(task.requiredTalent()))
      reject("participantId", "participant talent does not match task");
    if (participant.availability().stream()
        .noneMatch(
            w ->
                !w.start().isAfter(task.timeWindow().start())
                    && !w.end().isBefore(task.timeWindow().end())))
      reject("availability", "no provisioned availability covers this task");
  }

  private static void reject(String field, String message) {
    throw new DomainValidationException(Map.of(field, List.of(message)));
  }
}
