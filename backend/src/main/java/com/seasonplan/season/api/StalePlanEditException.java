package com.seasonplan.season.api;

public final class StalePlanEditException extends RuntimeException {
  public StalePlanEditException() {
    super("The plan changed. Reload it before editing.");
  }
}
