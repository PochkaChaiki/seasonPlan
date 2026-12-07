package com.seasonplan.notification.api;

import java.util.Set;
import java.util.UUID;

/** Resolves logical intent tokens to active inbox owners. An empty result can be retried. */
public interface NotificationRecipientDirectory {
    Set<UUID> resolve(String intent);
    boolean isActive(UUID userId);
}
