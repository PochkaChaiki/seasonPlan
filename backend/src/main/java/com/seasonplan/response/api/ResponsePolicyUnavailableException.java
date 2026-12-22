package com.seasonplan.response.api;

/** Signals a failure concerning response policy unavailable. */
public final class ResponsePolicyUnavailableException extends RuntimeException {
  /** Creates a response policy unavailable exception. */
  public ResponsePolicyUnavailableException() {
    super("manual-response-v1 unavailable");
  }
}
