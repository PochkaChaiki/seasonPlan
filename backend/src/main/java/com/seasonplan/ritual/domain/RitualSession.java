package com.seasonplan.ritual.domain;

import com.seasonplan.shared.domain.ExecutionTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** One ritual attempt, including its protocol events and final outcome. */
public record RitualSession(
    UUID id,
    UUID seasonPlanId,
    int attempt,
    String starter,
    Instant startedAt,
    Instant completedAt,
    List<Participant> participants,
    List<Event> events,
    Result result,
    String failureCode,
    String failureMessage) {
  /** Allowed result values for ritual session. */
  public enum Result {
    SUCCESS,
    FAILED
  }

  /** Participant for ritual session. */
  public record Participant(String fairyId, String role, Instant confirmedAt) {
    /** Initializes the participant and validates its inputs. */
    public Participant {
      requireText(fairyId);
      requireText(role);
      Objects.requireNonNull(confirmedAt);
      confirmedAt = ExecutionTime.canonical(confirmedAt);
    }
  }

  /** Event for ritual session. */
  public record Event(Instant occurredAt, String type, String payload, String actorId) {
    /** Historical events have no invented actor evidence. */
    public Event(Instant occurredAt, String type, String payload) {
      this(occurredAt, type, payload, null);
    }

    /** Initializes the event and validates its inputs. */
    public Event {
      Objects.requireNonNull(occurredAt);
      requireText(type);
      Objects.requireNonNull(payload);
      occurredAt = ExecutionTime.canonical(occurredAt);
      if (actorId != null) {
        requireText(actorId);
      }
    }
  }

  /** Initializes the ritual session and validates its inputs. */
  public RitualSession {
    Objects.requireNonNull(id);
    Objects.requireNonNull(seasonPlanId);
    Objects.requireNonNull(startedAt);
    requireText(starter);
    startedAt = ExecutionTime.canonical(startedAt);
    if (completedAt != null) {
      completedAt = ExecutionTime.canonical(completedAt);
    }
    if (attempt < 1) {
      throw new IllegalArgumentException("attempt must be positive");
    }
    participants = List.copyOf(participants);
    events = List.copyOf(events);
    if (participants.isEmpty()) {
      throw new IllegalArgumentException("participants are required");
    }
    if ((result == null) != (completedAt == null)) {
      throw new IllegalArgumentException("result requires completion time");
    }
    if (completedAt != null
        && (completedAt.isBefore(startedAt)
            || (!events.isEmpty()
                && completedAt.isBefore(events.get(events.size() - 1).occurredAt())))) {
      throw new IllegalArgumentException("completion precedes ritual events");
    }
    if (result == Result.FAILED) {
      requireText(failureCode);
      requireText(failureMessage);
    } else if (failureCode != null || failureMessage != null) {
      throw new IllegalArgumentException("only failed sessions have failure details");
    }
  }

  /** Starts the ritual session. */
  public static RitualSession start(
      UUID id,
      UUID planId,
      int attempt,
      String actor,
      Instant now,
      List<Participant> participants) {
    return new RitualSession(
        id, planId, attempt, actor, now, null, participants, List.of(), null, null, null);
  }

  /** Reports whether the ritual session is in progress. */
  public boolean inProgress() {
    return result == null;
  }

  /** Adds the event. */
  public RitualSession addEvent(Event event) {
    requireInProgress();
    Instant previous = events.isEmpty() ? startedAt : events.get(events.size() - 1).occurredAt();
    if (event.occurredAt().isBefore(previous)) {
      throw new IllegalArgumentException("ritual events must be ordered");
    }
    List<Event> updated = new ArrayList<>(events);
    updated.add(event);
    return new RitualSession(
        id,
        seasonPlanId,
        attempt,
        starter,
        startedAt,
        null,
        participants,
        updated,
        null,
        null,
        null);
  }

  /** Returns the succeed. */
  public RitualSession succeed(Instant now) {
    return finish(Result.SUCCESS, null, null, now);
  }

  /** Records failure for the ritual session. */
  public RitualSession fail(String code, String message, Instant now) {
    return finish(Result.FAILED, code, message, now);
  }

  private RitualSession finish(Result result, String code, String message, Instant now) {
    requireInProgress();
    return new RitualSession(
        id,
        seasonPlanId,
        attempt,
        starter,
        startedAt,
        now,
        participants,
        events,
        result,
        code,
        message);
  }

  private void requireInProgress() {
    if (!inProgress()) {
      throw new IllegalArgumentException("completed ritual is immutable");
    }
  }

  private static void requireText(String value) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("non-blank value required");
    }
  }
}
