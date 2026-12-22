package com.seasonplan.response.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Incident recorded against a season and its response state. */
public record MagicIncident(
    UUID id,
    UUID seasonPlanId,
    Type type,
    Severity severity,
    Status status,
    String cause,
    String consequences,
    String openedBy,
    Instant openedAt) {
  /** Allowed type values for magic incident. */
  public enum Type {
    RITUAL,
    POLLEN,
    CLIMATE,
    ASSIGNMENT,
    SECURITY
  }

  /** Allowed severity values for magic incident. */
  public enum Severity {
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL
  }

  /** Allowed status values for magic incident. */
  public enum Status {
    OPEN,
    IN_PROGRESS,
    RESOLVED,
    CLOSED
  }

  /** Initializes the magic incident and validates its inputs. */
  public MagicIncident {
    Objects.requireNonNull(id);
    Objects.requireNonNull(seasonPlanId);
    Objects.requireNonNull(type);
    Objects.requireNonNull(severity);
    Objects.requireNonNull(status);
    Objects.requireNonNull(openedAt);
    if (cause == null
        || cause.isBlank()
        || consequences == null
        || consequences.isBlank()
        || openedBy == null
        || openedBy.isBlank()) {
      throw new IllegalArgumentException("incident details are required");
    }
  }

  /** Reports whether the magic incident is operational. */
  public boolean operational() {
    return status == Status.OPEN || status == Status.IN_PROGRESS;
  }

  /** Reports whether the magic incident is critical. */
  public boolean critical() {
    return operational() && severity == Severity.CRITICAL;
  }

  /** Resolves the magic incident. */
  public MagicIncident resolve() {
    if (!operational()) {
      throw new IllegalArgumentException("only operational incidents can be resolved");
    }
    return withStatus(Status.RESOLVED);
  }

  /** Reopens the magic incident. */
  public MagicIncident reopen() {
    if (operational()) {
      throw new IllegalArgumentException("incident is already operational");
    }
    return withStatus(Status.OPEN);
  }

  /** Returns a copy of the incident with the specified severity. */
  public MagicIncident withSeverity(Severity value) {
    return new MagicIncident(
        id, seasonPlanId, type, value, status, cause, consequences, openedBy, openedAt);
  }

  private MagicIncident withStatus(Status value) {
    return new MagicIncident(
        id, seasonPlanId, type, severity, value, cause, consequences, openedBy, openedAt);
  }
}
