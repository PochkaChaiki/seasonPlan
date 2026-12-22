package com.seasonplan.notification.adapter.out.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.notification.api.NotificationOutbox;
import com.seasonplan.shared.adapter.out.persistence.JdbcJson;
import java.sql.Timestamp;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Transactional event and per-intent/channel resolution storage. */
@Repository("pollenConsumptionOutbox")
public class JdbcNotificationOutbox implements NotificationOutbox {
  private final JdbcTemplate jdbc;
  private final ObjectMapper mapper;

  /** Creates a JDBC notification outbox from the supplied JDBC and mapper. */
  public JdbcNotificationOutbox(JdbcTemplate jdbc, ObjectMapper mapper) {
    this.jdbc = jdbc;
    this.mapper = mapper;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void enqueue(Event event) {
    int inserted =
        jdbc.update(
            """
            insert into notification_outbox
                (event_id, season_plan_id, event_type, recipients, channels, message, occurred_at)
            values (?, ?, ?, cast(? as jsonb), cast(? as jsonb), ?, ?)
            on conflict (event_id) do nothing
            """,
            event.deduplicationKey(),
            event.seasonPlanId(),
            event.type(),
            JdbcJson.write(mapper, event.recipients()),
            JdbcJson.write(mapper, event.channels()),
            event.message(),
            Timestamp.from(event.occurredAt()));
    if (inserted == 0 || event.recipients().isEmpty() || event.channels().isEmpty()) {
      return;
    }
    jdbc.update(
        """
        insert into notification_recipient_resolutions (event_id, intent, channels, next_attempt_at, expires_at)
        select e.event_id, targets.intent, array(select jsonb_array_elements_text(e.channels)),
               e.occurred_at, e.occurred_at + interval '24 hours'
          from notification_outbox e
          cross join lateral jsonb_array_elements_text(e.recipients) targets(intent)
         where e.event_id = ?
        """,
        event.deduplicationKey());
  }
}
