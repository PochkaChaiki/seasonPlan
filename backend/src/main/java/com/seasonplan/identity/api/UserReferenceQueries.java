package com.seasonplan.identity.api;

import java.util.Optional;
import java.util.UUID;

/** Read operations for user reference. */
public interface UserReferenceQueries {
  /** User reference for user reference queries. */
  record UserReference(UUID userId, String displayName) {}

  /** Finds the active user. */
  Optional<UserReference> findActiveUser(UUID userId);
}
