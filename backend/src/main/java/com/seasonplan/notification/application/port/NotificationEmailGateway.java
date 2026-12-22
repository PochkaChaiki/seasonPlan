package com.seasonplan.notification.application.port;

import com.seasonplan.notification.api.NotificationOutbox;

/** Integration boundary for notification email. */
public interface NotificationEmailGateway {
  /** Sends the event. */
  void send(NotificationOutbox.Event event, String recipientId);
}
