package com.seasonplan.identity.api;

/** Signals a failure concerning user administration. */
public class UserAdministrationException extends RuntimeException {
  /** Allowed kind values for user administration exception. */
  public enum Kind {
    VALIDATION,
    DUPLICATE_USERNAME,
    INVALID_CURRENT_PASSWORD,
    ACCOUNT_NOT_FOUND,
    ACCOUNT_PROTECTED,
    ACCOUNT_HAS_UNRESOLVED_ASSIGNMENTS,
    ACCOUNT_HAS_UNRESOLVED_CORRECTIONS,
    ACCOUNT_HAS_UNRESOLVED_PLANS
  }

  private final Kind kind;

  /** Creates an user administration exception with the supplied kind. */
  public UserAdministrationException(Kind kind, String message) {
    super(message);
    this.kind = kind;
  }

  /** Returns the kind. */
  public Kind kind() {
    return kind;
  }
}
