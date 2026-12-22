package com.seasonplan.work.domain;

import com.seasonplan.shared.domain.ExecutionTime;
import java.util.UUID;

/** Assignment of a participant to a task in a defined role. */
public class FairyAssignment {
  private UUID id;
  private UUID magicTaskId;
  private String fairyId;
  private String role;
  private String talent;
  private AssignmentStatus status;
  private java.time.Instant confirmedAt;

  /** Initializes the fairy assignment. */
  public FairyAssignment() {}

  /** Initializes the fairy assignment and validates its inputs. */
  public FairyAssignment(
      UUID id,
      UUID magicTaskId,
      String fairyId,
      String role,
      String talent,
      AssignmentStatus status) {
    this(id, magicTaskId, fairyId, role, talent, status, null);
  }

  /** Initializes the fairy assignment and validates its inputs. */
  public FairyAssignment(
      UUID id,
      UUID magicTaskId,
      String fairyId,
      String role,
      String talent,
      AssignmentStatus status,
      java.time.Instant confirmedAt) {
    this.confirmedAt = ExecutionTime.canonical(confirmedAt);
    this.id = id;
    this.magicTaskId = magicTaskId;
    this.fairyId = fairyId;
    this.role = role;
    this.talent = talent;
    this.status = status;
  }

  /** Returns the unique identifier of the fairy assignment. */
  public UUID id() {
    return id;
  }

  /** Returns the magic task ID. */
  public UUID magicTaskId() {
    return magicTaskId;
  }

  /** Returns the fairy ID. */
  public String fairyId() {
    return fairyId;
  }

  /** Returns the role. */
  public String role() {
    return role;
  }

  /** Returns the talent. */
  public String talent() {
    return talent;
  }

  /** Returns the confirmation time, or {@code null} before confirmation. */
  public java.time.Instant confirmedAt() {
    return confirmedAt;
  }

  /** Returns the status. */
  public AssignmentStatus status() {
    return status;
  }

  /** Retires the assignment so it no longer contributes to current participation. */
  public void supersede() {
    if (status == AssignmentStatus.SUPERSEDED) {
      throw new IllegalStateException("assignment is already superseded");
    }
    status = AssignmentStatus.SUPERSEDED;
  }

  /** Confirms the fairy assignment. */
  public void confirm(java.time.Instant time) {
    if (status != AssignmentStatus.PROPOSED || time == null) {
      throw new IllegalStateException("only a proposed assignment can be confirmed with a time");
    }
    status = AssignmentStatus.CONFIRMED;
    confirmedAt = ExecutionTime.canonical(time);
  }
}
