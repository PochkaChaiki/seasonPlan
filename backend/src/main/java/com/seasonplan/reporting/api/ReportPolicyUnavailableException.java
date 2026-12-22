package com.seasonplan.reporting.api;

/** Signals a failure concerning report policy unavailable. */
public final class ReportPolicyUnavailableException extends IllegalStateException {
  /** Creates a report policy unavailable exception. */
  public ReportPolicyUnavailableException() {
    super("report policy unavailable: approved version required");
  }
}
