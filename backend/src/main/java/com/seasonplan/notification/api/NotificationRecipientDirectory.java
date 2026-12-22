package com.seasonplan.notification.api;

import java.util.Set;
import java.util.UUID;

/** Resolves logical intent tokens to active inbox owners. An empty result can be retried. */
public interface NotificationRecipientDirectory {
  /** Resolves the notification recipient directory. */
  Set<UUID> resolve(String intent);

  /** Reports whether the notification recipient directory is active. */
  boolean isActive(UUID userId);
}
