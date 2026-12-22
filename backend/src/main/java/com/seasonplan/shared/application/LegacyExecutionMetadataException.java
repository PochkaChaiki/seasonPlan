package com.seasonplan.shared.application;

/** A historical record cannot be represented safely until an operator supplies real metadata. */
public final class LegacyExecutionMetadataException extends IllegalStateException {
  /** Creates a legacy execution metadata exception with the supplied source. */
  public LegacyExecutionMetadataException(String source) {
    super("Legacy " + source + " records need operator remediation before execution operations");
  }
}
