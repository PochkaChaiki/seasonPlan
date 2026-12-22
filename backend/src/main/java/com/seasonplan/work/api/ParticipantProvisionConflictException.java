package com.seasonplan.work.api;

/** A registration cannot reuse an existing participant identity or account link. */
public final class ParticipantProvisionConflictException extends RuntimeException {
  /** Stable reasons for rejecting a registration. */
  public enum Code {
    PARTICIPANT_ID_UNAVAILABLE,
    PARTICIPANT_ACCOUNT_ALREADY_LINKED
  }

  private final Code code;

  /** Creates a conflict with its public reason and message. */
  public ParticipantProvisionConflictException(Code code, String message) {
    super(message);
    this.code = code;
  }

  /** Returns the conflict reason. */
  public Code code() {
    return code;
  }
}
