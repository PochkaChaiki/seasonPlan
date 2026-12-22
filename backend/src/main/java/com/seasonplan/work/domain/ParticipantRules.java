package com.seasonplan.work.domain;

import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.work.api.ParticipantFacts;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** Business constraints for participant. */
public final class ParticipantRules {
  private ParticipantRules() {}

  /** Checks the valid before allowing the operation. */
  public static void requireValid(ParticipantFacts facts) {
    if (facts == null
        || invalidText(facts.id())
        || facts.id().length() > 120
        || invalidText(facts.displayName())
        || facts.talents().stream().anyMatch(t -> invalidText(t) || t.length() > 120)
        || new HashSet<>(facts.availability()).size() != facts.availability().size()
        || facts.availability().stream()
            .anyMatch(w -> w.start() == null || w.end() == null || !w.start().isBefore(w.end()))) {
      reject("participant", "invalid participant facts");
    }
  }

  /** Rejects operations when participant is unavailable. */
  public static void requireAvailable(ParticipantFacts participant, MagicTask task) {
    if (!participant.talents().contains(task.requiredTalent())) {
      reject("participantId", "participant talent does not match task");
    }
    if (participant.availability().stream()
        .noneMatch(
            w ->
                !w.start().isAfter(task.timeWindow().start())
                    && !w.end().isBefore(task.timeWindow().end()))) {
      reject("availability", "no provisioned availability covers this task");
    }
  }

  private static boolean invalidText(String text) {
    return text == null || text.isBlank() || text.indexOf('\0') >= 0;
  }

  private static void reject(String field, String message) {
    throw new DomainValidationException(Map.of(field, List.of(message)));
  }
}
