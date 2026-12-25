package com.seasonplan.work.api;

/** A version or assignment conflict prevented a participant update. */
public final class ParticipantProfileConflictException extends RuntimeException {
  /** The reason why the edit could not commit. */
  public enum Kind {
    STALE,
    ASSIGNMENT
  }

  private final Kind kind;

  /** Creates an edit conflict with a client-facing reason. */
  public ParticipantProfileConflictException(Kind kind, String message) {
    super(message);
    this.kind = kind;
  }

  /** Returns the conflict reason. */
  public Kind kind() {
    return kind;
  }
}
