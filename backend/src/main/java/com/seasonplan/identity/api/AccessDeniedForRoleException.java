package com.seasonplan.identity.api;

/** Signals a failure concerning access denied for role. */
public class AccessDeniedForRoleException extends RuntimeException {
  /** Creates an access denied for role exception with the supplied message. */
  public AccessDeniedForRoleException(String message) {
    super(message);
  }

  /** Creates an access denied for role exception with the supplied role. */
  public AccessDeniedForRoleException(ActorRole role) {
    super("role is not allowed for this command: " + role);
  }
}
