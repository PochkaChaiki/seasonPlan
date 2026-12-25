package com.seasonplan.work.domain;

import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.shared.domain.TimeWindow;
import com.seasonplan.work.api.ParticipantFacts;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

  /** Requires editable facts to be valid and representable without timestamp rounding. */
  public static void requireValidProfile(ParticipantFacts facts) {
    requireValid(facts);
    requireEditableTalents(facts.talents());
    if (facts.availability().isEmpty()
        || facts.availability().stream()
            .anyMatch(
                window ->
                    !supportedTimestamp(window.start()) || !supportedTimestamp(window.end()))) {
      reject(
          "availability",
          "provide windows with years 1 through 9999 and at most microsecond precision");
    }
  }

  /** Requires a nonempty set of exact, nonblank talent names. */
  public static void requireEditableTalents(Set<String> talents) {
    if (talents == null
        || talents.isEmpty()
        || talents.stream().anyMatch(t -> invalidText(t) || t.length() > 120)) {
      reject("talents", "provide at least one nonblank talent of at most 120 characters");
    }
  }

  /** Rejects operations when participant is unavailable. */
  public static void requireAvailable(ParticipantFacts participant, MagicTask task) {
    requireAvailable(participant, task.requiredTalent(), task.timeWindow());
  }

  /** Checks a required talent and window without requiring a mutable task. */
  public static void requireAvailable(
      ParticipantFacts participant, String talent, TimeWindow window) {
    if (!participant.talents().contains(talent)) {
      reject("participantId", "participant talent does not match task");
    }
    if (participant.availability().stream()
        .noneMatch(w -> !w.start().isAfter(window.start()) && !w.end().isBefore(window.end()))) {
      reject("availability", "no provisioned availability covers this task");
    }
  }

  private static boolean supportedTimestamp(LocalDateTime value) {
    return value.getYear() >= 1 && value.getYear() <= 9999 && value.getNano() % 1000 == 0;
  }

  private static boolean invalidText(String text) {
    return text == null || text.isBlank() || text.indexOf('\0') >= 0;
  }

  private static void reject(String field, String message) {
    throw new DomainValidationException(Map.of(field, List.of(message)));
  }
}
