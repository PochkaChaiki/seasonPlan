package com.seasonplan.reference.api;

public final class ReferenceUnavailableException extends IllegalStateException {
  private final String capability;

  public ReferenceUnavailableException(String capability) {
    super(capability + " unavailable");
    this.capability = capability;
  }

  public String capability() {
    return capability;
  }
}
