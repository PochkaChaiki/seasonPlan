package com.seasonplan.notification.adapter.out.persistence;

import com.seasonplan.notification.api.NotificationDeliveryGateway;
import com.seasonplan.notification.api.NotificationOutbox;
import com.seasonplan.notification.application.port.NotificationEmailGateway;
import java.sql.Timestamp;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Durable in-app sink and replaceable SMTP transport. */
public class JdbcNotificationDeliveryGateway implements NotificationDeliveryGateway {
  private final JdbcTemplate jdbc;
  private final NotificationEmailGateway email;

  /** Creates a JDBC notification delivery gateway from the supplied JDBC and email. */
  public JdbcNotificationDeliveryGateway(JdbcTemplate jdbc, NotificationEmailGateway email) {
    this.jdbc = jdbc;
    this.email = email;
  }

  @Override
  public void deliver(
      NotificationOutbox.Event event, UUID recipient, NotificationOutbox.Channel channel) {
    if (channel == NotificationOutbox.Channel.EMAIL) {
      email.send(event, recipient.toString());
      return;
    }
    jdbc.update(
        """
        insert into notification_inbox (event_id, recipient, season_plan_id, event_type, message, occurred_at)
        values (?, ?, ?, ?, ?, ?) on conflict (event_id, recipient) do nothing
        """,
        event.deduplicationKey(),
        recipient.toString(),
        event.seasonPlanId(),
        event.type(),
        event.message(),
        Timestamp.from(event.occurredAt()));
  }
}
