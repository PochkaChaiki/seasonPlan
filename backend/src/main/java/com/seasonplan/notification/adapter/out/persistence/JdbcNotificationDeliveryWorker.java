package com.seasonplan.notification.adapter.out.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.notification.api.NotificationDeliveryGateway;
import com.seasonplan.notification.api.NotificationOutbox;
import com.seasonplan.notification.api.NotificationRecipientDirectory;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Resolves committed intents, then handles each user's channel independently. */
public class JdbcNotificationDeliveryWorker {
  private static final int BATCH_SIZE = 100;
  private final JdbcTemplate jdbc;
  private final ObjectMapper mapper;
  private final NotificationDeliveryGateway gateway;
  private final NotificationRecipientDirectory directory;
  private final TransactionTemplate transaction;
  private final Clock clock;

  /** Initializes the JDBC notification delivery worker and validates its inputs. */
  public JdbcNotificationDeliveryWorker(
      JdbcTemplate jdbc,
      ObjectMapper mapper,
      NotificationDeliveryGateway gateway,
      NotificationRecipientDirectory directory,
      PlatformTransactionManager manager,
      Clock clock) {
    this.jdbc = jdbc;
    this.mapper = mapper;
    this.gateway = gateway;
    this.directory = directory;
    this.transaction = new TransactionTemplate(manager);
    this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    this.clock = clock;
  }

  /** Resolves recipients and attempts delivery for a bounded batch of pending notifications. */
  @Scheduled(
      fixedDelayString = "${notifications.poll-delay-ms:30000}",
      initialDelayString = "${notifications.initial-delay-ms:60000}")
  public void deliverPending() {
    transaction.executeWithoutResult(
        status -> {
          expire("notification_recipient_resolutions");
          expire("notification_user_deliveries");
        });
    for (int i = 0; i < BATCH_SIZE; i++) {
      if (!Boolean.TRUE.equals(transaction.execute(status -> resolveOne()))) {
        break;
      }
    }
    for (int i = 0; i < BATCH_SIZE; i++) {
      if (!Boolean.TRUE.equals(transaction.execute(status -> deliverOne()))) {
        break;
      }
    }
  }

  private void expire(String table) {
    // The two table names are owner constants. SKIP LOCKED avoids blocking on another worker's SMTP
    // attempt.
    jdbc.update(
        """
        update %s set status = 'EXPIRED' where ctid in (
            select ctid from %s where status = 'PENDING' and expires_at <= ?
            order by expires_at limit ? for update skip locked
        )
        """
            .formatted(table, table),
        Timestamp.from(clock.instant()),
        BATCH_SIZE);
  }

  private boolean resolveOne() {
    Instant now = clock.instant();
    var rows =
        jdbc.query(
            """
            select event_id, intent, attempts, expires_at
              from notification_recipient_resolutions
             where status = 'PENDING' and next_attempt_at <= ? and expires_at > ?
               and exists (select 1 from notification_outbox o
                 join operational_season_plan_ids p on p.id = o.season_plan_id
                 where o.event_id = notification_recipient_resolutions.event_id)
             order by next_attempt_at, event_id, intent limit 1 for update skip locked
            """,
            (rs, row) ->
                new Resolution(
                    rs.getString(1), rs.getString(2), rs.getInt(3), rs.getTimestamp(4).toInstant()),
            Timestamp.from(now),
            Timestamp.from(now));
    if (rows.isEmpty()) {
      return false;
    }
    Resolution resolution = rows.get(0);
    Set<UUID> users = directory.resolve(resolution.intent());
    if (users.isEmpty()) {
      jdbc.update(
          """
          update notification_recipient_resolutions set attempts = attempts + 1, next_attempt_at = ?
           where event_id = ? and intent = ?
          """,
          nextAttempt(now, resolution.attempts(), resolution.expiresAt()),
          resolution.eventId(),
          resolution.intent());
      return true;
    }
    // Use the same resolved membership for both channels; overlap with other intents is harmless.
    for (UUID user : users.stream().sorted().toList()) {
      jdbc.update(
          """
          insert into notification_user_deliveries(event_id, recipient, channel, next_attempt_at, expires_at)
          select event_id, ?, unnest(channels), ?, expires_at
            from notification_recipient_resolutions where event_id = ? and intent = ?
          on conflict (event_id, recipient, channel) do nothing
          """,
          user,
          Timestamp.from(now),
          resolution.eventId(),
          resolution.intent());
    }
    jdbc.update(
        """
        update notification_recipient_resolutions set status = 'RESOLVED', attempts = attempts + 1, resolved_at = ?
         where event_id = ? and intent = ?
        """,
        Timestamp.from(now),
        resolution.eventId(),
        resolution.intent());
    return true;
  }

  private boolean deliverOne() {
    Instant now = clock.instant();
    List<Delivery> rows =
        jdbc.query(
            """
            select d.event_id, d.recipient, d.channel, d.attempts, d.expires_at,
                   o.season_plan_id, o.event_type, o.recipients, o.channels, o.message, o.occurred_at
              from notification_user_deliveries d join notification_outbox o on o.event_id = d.event_id
             where d.status = 'PENDING' and d.next_attempt_at <= ? and d.expires_at > ?
               and o.season_plan_id in (select id from operational_season_plan_ids)
             order by d.next_attempt_at, d.event_id, d.recipient, d.channel
             limit 1 for update of d skip locked
            """,
            (rs, row) ->
                new Delivery(
                    rs.getString("event_id"),
                    rs.getObject("recipient", UUID.class),
                    NotificationOutbox.Channel.valueOf(rs.getString("channel")),
                    rs.getInt("attempts"),
                    rs.getTimestamp("expires_at").toInstant(),
                    rs.getObject("season_plan_id", UUID.class),
                    rs.getString("event_type"),
                    rs.getString("recipients"),
                    rs.getString("channels"),
                    rs.getString("message"),
                    rs.getTimestamp("occurred_at").toInstant()),
            Timestamp.from(now),
            Timestamp.from(now));
    if (rows.isEmpty()) {
      return false;
    }
    Delivery delivery = rows.get(0);
    boolean delivered = false;
    if (directory.isActive(delivery.recipient())) {
      // A PostgreSQL statement failure aborts the transaction until the channel attempt is rolled
      // back.
      jdbc.execute("savepoint notification_channel_attempt");
      try {
        gateway.deliver(event(delivery), delivery.recipient(), delivery.channel());
        delivered = true;
      } catch (RuntimeException failure) {
        jdbc.execute("rollback to savepoint notification_channel_attempt");
      }
      jdbc.execute("release savepoint notification_channel_attempt");
    }
    if (delivered) {
      jdbc.update(
          """
          update notification_user_deliveries set status = 'DELIVERED', attempts = attempts + 1, delivered_at = ?
           where event_id = ? and recipient = ? and channel = ?
          """,
          Timestamp.from(now),
          delivery.eventId(),
          delivery.recipient(),
          delivery.channel().name());
    } else {
      jdbc.update(
          """
          update notification_user_deliveries set attempts = attempts + 1, next_attempt_at = ?
           where event_id = ? and recipient = ? and channel = ?
          """,
          nextAttempt(now, delivery.attempts(), delivery.expiresAt()),
          delivery.eventId(),
          delivery.recipient(),
          delivery.channel().name());
    }
    return true;
  }

  private static Timestamp nextAttempt(Instant now, int attempts, Instant expiresAt) {
    Instant next = now.plusSeconds(1L << Math.min(attempts, 16));
    return Timestamp.from(next.isAfter(expiresAt) ? expiresAt : next);
  }

  private NotificationOutbox.Event event(Delivery delivery) {
    try {
      Set<String> recipients = mapper.readValue(delivery.recipients(), new TypeReference<>() {});
      Set<NotificationOutbox.Channel> channels =
          mapper.readValue(delivery.channels(), new TypeReference<>() {});
      return new NotificationOutbox.Event(
          delivery.eventId(),
          delivery.planId(),
          delivery.type(),
          recipients,
          channels,
          delivery.message(),
          delivery.occurredAt());
    } catch (JsonProcessingException error) {
      throw new IllegalStateException("invalid outbox payload", error);
    }
  }

  private record Resolution(String eventId, String intent, int attempts, Instant expiresAt) {}

  private record Delivery(
      String eventId,
      UUID recipient,
      NotificationOutbox.Channel channel,
      int attempts,
      Instant expiresAt,
      UUID planId,
      String type,
      String recipients,
      String channels,
      String message,
      Instant occurredAt) {}
}
