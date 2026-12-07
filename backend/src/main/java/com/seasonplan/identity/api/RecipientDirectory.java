package com.seasonplan.identity.api;

import java.util.Set;
import java.util.UUID;

/** Current active account IDs for one business role; not delivery addresses. */
public interface RecipientDirectory {
    Set<UUID> activeUsersForRole(ActorRole role);
}
