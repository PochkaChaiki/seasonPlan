package com.seasonplan.response.api;

public final class ResponsePolicyUnavailableException extends RuntimeException {
  public ResponsePolicyUnavailableException() {
    super("manual-response-v1 unavailable");
  }
}
