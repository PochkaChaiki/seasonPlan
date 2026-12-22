package com.seasonplan.identity.api;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Provider-neutral authenticated application identity. */
public record CurrentActor(
    UUID userId, String username, Set<ActorRole> roles, boolean systemAdministrator) {
  /** Initializes the current actor and validates its inputs. */
  public CurrentActor(UUID userId, String username, Set<ActorRole> roles) {
    this(userId, username, roles, false);
  }

  /** Initializes the current actor and validates its inputs. */
  public CurrentActor {
    Objects.requireNonNull(userId, "userId");
    Objects.requireNonNull(username, "username");
    roles = Set.copyOf(roles);
  }
}
