package com.seasonplan.identity.api;

import java.util.Optional;
import java.util.UUID;

public interface UserReferenceQueries {
    record UserReference(UUID userId, String displayName) { }

    Optional<UserReference> findActiveUser(UUID userId);
}
