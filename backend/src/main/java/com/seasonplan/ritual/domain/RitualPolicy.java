package com.seasonplan.ritual.domain;

import com.seasonplan.ritual.api.RitualReadinessChecker.Readiness;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.domain.DomainValidationException;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Launch and completion decisions. No persistence, provider access or framework dependencies. */
public final class RitualPolicy {
  private RitualPolicy() {}

  /** Failure for ritual policy. */
  public record Failure(String code, String message) {}

  /** Checks the start status before allowing the operation. */
  public static void requireStartStatus(SeasonPlanStatus status) {
    if (status != SeasonPlanStatus.RITUAL_READY) {
      reject("status", "operation is not allowed in " + status);
    }
  }

  /** Prevents a new attempt when one is in progress or already succeeded. */
  public static void requireNoRunningOrSuccessfulAttempt(List<RitualSession> previous) {
    if (previous.stream()
        .anyMatch(
            session -> session.inProgress() || session.result() == RitualSession.Result.SUCCESS)) {
      reject("ritualSession", "an attempt is already running or successful");
    }
  }

  /** Starts the ritual. */
  public static RitualSession start(
      UUID id,
      UUID planId,
      List<RitualSession> previous,
      Readiness check,
      boolean critical,
      String actor,
      Instant now) {
    requireNoRunningOrSuccessfulAttempt(previous);
    if (!check.blockers().isEmpty() || critical) {
      reject("readiness", "ritual readiness failed: " + check.blockers());
    }
    int attempt = previous.stream().mapToInt(RitualSession::attempt).max().orElse(0) + 1;
    return RitualSession.start(id, planId, attempt, actor, now, check.participants());
  }

  /** Checks the diagnostic status before allowing the operation. */
  public static void requireDiagnosticStatus(SeasonPlanStatus status) {
    if (status != SeasonPlanStatus.RITUAL_READY) {
      reject("status", "operation is not allowed in " + status);
    }
  }

  /** Validates the failure. */
  public static void validateFailure(String code, String message) {
    if ((code == null) != (message == null)) {
      throw new IllegalArgumentException("failure code and message must be supplied together");
    }
  }

  /** Reports whether the ritual needs readiness. */
  public static boolean needsReadiness(String failureCode) {
    return failureCode == null;
  }

  /** Requires an attempt that is still open before it can be finished. */
  public static void requireFinishable(SeasonPlanStatus status, String failureCode) {
    requireDiagnosticStatus(status);
  }

  /** Finishes the ritual. */
  public static RitualSession finish(
      RitualSession session,
      SeasonPlanStatus status,
      String code,
      String message,
      Readiness check,
      boolean critical,
      Instant now) {
    validateFailure(code, message);
    requireFinishable(status, code);
    if (code != null) {
      return session.fail(code, message, now);
    }
    Failure failure =
        completionFailure(
            session, check.blockers(), check.participants(), check.requiredEvents(), critical);
    return failure == null
        ? session.succeed(now)
        : session.fail(failure.code(), failure.message(), now);
  }

  /** Returns the completion failure. */
  public static Failure completionFailure(
      RitualSession session,
      List<String> blockers,
      List<RitualSession.Participant> participants,
      Collection<String> requiredEvents,
      boolean criticalIncident) {
    if (!blockers.isEmpty()
        || criticalIncident
        || !new HashSet<>(participants).equals(new HashSet<>(session.participants()))) {
      return new Failure("READINESS_BLOCKED", "Проверка готовности не пройдена");
    }
    if (!session.events().stream()
        .map(RitualSession.Event::type)
        .toList()
        .containsAll(requiredEvents)) {
      return new Failure("MISSING_EVENTS", "Не завершены обязательные события ритуала");
    }
    return null;
  }

  private static void reject(String field, String message) {
    throw new DomainValidationException(Map.of(field, List.of(message)));
  }
}
