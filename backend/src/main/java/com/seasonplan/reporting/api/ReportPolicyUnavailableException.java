package com.seasonplan.reporting.api;

public final class ReportPolicyUnavailableException extends IllegalStateException {
  public ReportPolicyUnavailableException() {
    super("report policy unavailable: approved version required");
  }
}
