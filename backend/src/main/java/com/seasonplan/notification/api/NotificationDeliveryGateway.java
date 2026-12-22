package com.seasonplan.notification.api;

import java.util.UUID;

/**
 * Attempts one channel for a resolved user. The in-app sink is idempotent; SMTP can be repeated
 * after an ambiguous result.
 */
public interface NotificationDeliveryGateway {
  /** Delivers the notification delivery. */
  void deliver(NotificationOutbox.Event event, UUID recipient, NotificationOutbox.Channel channel);
}
