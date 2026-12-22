package com.seasonplan.identity.domain;

import com.seasonplan.identity.api.ActorRole;
import java.util.Set;
import java.util.UUID;

/** Immutable data describing managed user. */
public record ManagedUser(
    UUID id, String username, String displayName, boolean enabled, Set<ActorRole> roles) {
  /** Initializes the managed user and validates its inputs. */
  public ManagedUser {
    roles = Set.copyOf(roles);
  }
}
