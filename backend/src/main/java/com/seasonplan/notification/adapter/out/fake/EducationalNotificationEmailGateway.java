package com.seasonplan.notification.adapter.out.fake;

import com.seasonplan.notification.api.NotificationOutbox;
import com.seasonplan.notification.application.port.NotificationEmailGateway;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.LoggerFactory;

/** Process-local educational transport; delivery history is lost on restart. */
public final class EducationalNotificationEmailGateway implements NotificationEmailGateway {
  /** Delivery for educational notification email gateway. */
  public record Delivery(NotificationOutbox.Event event, String recipientId) {}

  private record Key(String eventId, String recipientId) {}

  private final ConcurrentHashMap<Key, Delivery> deliveries = new ConcurrentHashMap<>();

  @Override
  public void send(NotificationOutbox.Event event, String recipientId) {
    var key = new Key(event.deduplicationKey(), recipientId);
    if (deliveries.putIfAbsent(key, new Delivery(event, recipientId)) == null) {
      LoggerFactory.getLogger(EducationalNotificationEmailGateway.class)
          .info("Simulated email delivery event={} recipient={}", key.eventId(), key.recipientId());
    }
  }

  /** Returns the deliveries. */
  public List<Delivery> deliveries() {
    return List.copyOf(deliveries.values());
  }
}
