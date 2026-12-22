package com.seasonplan.shared.application;

/** Signals a failure concerning not found. */
public class NotFoundException extends RuntimeException {
  /** Creates a not found exception with the supplied message. */
  public NotFoundException(String message) {
    super(message);
  }
}
