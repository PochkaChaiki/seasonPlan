package com.seasonplan.identity.application.port;

/** Capability boundary for password hasher. */
public interface PasswordHasher {
  /** Encodes the password. */
  String encode(String password);

  /** Tests whether the supplied facts satisfy the password hasher check. */
  boolean matches(String password, String encodedHash);
}
