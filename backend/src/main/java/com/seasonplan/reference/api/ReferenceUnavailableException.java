package com.seasonplan.reference.api;

/** Signals a failure concerning reference unavailable. */
public final class ReferenceUnavailableException extends IllegalStateException {
  private final String capability;

  /** Creates a reference unavailable exception with the supplied capability. */
  public ReferenceUnavailableException(String capability) {
    super(capability + " unavailable");
    this.capability = capability;
  }

  /** Returns the capability. */
  public String capability() {
    return capability;
  }
}
