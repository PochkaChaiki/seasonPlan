package com.seasonplan.pollen.api;

/**
 * Tree could not supply an authoritative result; callers must not fall back to local projections.
 */
public class PollenTreeUnavailableException extends RuntimeException {
  /** Creates a Pollen Tree unavailable exception with the supplied message. */
  public PollenTreeUnavailableException(String message) {
    super(message);
  }

  /** Creates a Pollen Tree unavailable exception with the supplied message. */
  public PollenTreeUnavailableException(String message, Throwable cause) {
    super(message, cause);
  }
}
