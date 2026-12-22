package com.seasonplan.notification.application;

import com.seasonplan.notification.api.NotificationInboxItem;
import com.seasonplan.notification.api.NotificationInboxQueries;
import com.seasonplan.notification.api.NotificationRecipientDirectory;
import com.seasonplan.notification.application.port.NotificationInboxRepository;
import java.util.List;
import java.util.UUID;

/** Coordinates notification inbox operations. */
public final class NotificationInboxService implements NotificationInboxQueries {
  private final NotificationInboxRepository inbox;
  private final NotificationRecipientDirectory recipients;

  /** Creates a notification inbox service from the supplied inbox and recipients. */
  public NotificationInboxService(
      NotificationInboxRepository inbox, NotificationRecipientDirectory recipients) {
    this.inbox = inbox;
    this.recipients = recipients;
  }

  @Override
  public List<NotificationInboxItem> findLatestByRecipient(UUID recipientId) {
    return recipients.isActive(recipientId)
        ? List.copyOf(inbox.findLatestByRecipient(recipientId))
        : List.of();
  }
}
