package com.seasonplan.season.api;

/** Signals a failure concerning stale plan edit. */
public final class StalePlanEditException extends RuntimeException {
  /** Creates a stale plan edit exception. */
  public StalePlanEditException() {
    super("The plan changed. Reload it before editing.");
  }
}
