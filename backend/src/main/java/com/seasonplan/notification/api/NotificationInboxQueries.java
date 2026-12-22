package com.seasonplan.notification.api;

import java.util.List;
import java.util.UUID;

/** Read operations for notification inbox. */
public interface NotificationInboxQueries {
  /** Trusted owner ID only; HTTP calls must use the authenticated session ID. */
  List<NotificationInboxItem> findLatestByRecipient(UUID recipientId);
}
