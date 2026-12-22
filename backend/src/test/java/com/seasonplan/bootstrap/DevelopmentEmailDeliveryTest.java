package com.seasonplan.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.seasonplan.notification.adapter.out.fake.EducationalNotificationEmailGateway;
import com.seasonplan.notification.adapter.out.mail.SmtpNotificationEmailGateway;
import com.seasonplan.notification.api.NotificationOutbox;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;

class DevelopmentEmailDeliveryTest {
  @Test
  void pipelineSimulatesEmailAndDeduplicatesByEventAndRecipient() {
    var config = new NotificationDeliveryConfiguration();
    var env = new MockEnvironment();
    env.setActiveProfiles("dev");
    var email =
        (EducationalNotificationEmailGateway)
            config.notificationEmailGateway(
                env, new NotificationDeliveryConfiguration.SmtpSettings(), id -> id);
    var gateway = config.notificationDeliveryGateway(mock(JdbcTemplate.class), email);
    var event =
        new NotificationOutbox.Event(
            "event-1",
            UUID.randomUUID(),
            "NOTICE",
            Set.of("planner"),
            Set.of(NotificationOutbox.Channel.EMAIL),
            "message",
            Instant.EPOCH);
    var user = UUID.randomUUID();
    gateway.deliver(event, user, NotificationOutbox.Channel.EMAIL);
    gateway.deliver(event, user, NotificationOutbox.Channel.EMAIL);
    gateway.deliver(event, UUID.randomUUID(), NotificationOutbox.Channel.EMAIL);
    assertThat(email.deliveries()).hasSize(2);
    assertThat(email.deliveries())
        .anySatisfy(
            delivery -> {
              assertThat(delivery.recipientId()).isEqualTo(user.toString());
              assertThat(delivery.event()).isEqualTo(event);
            });
  }

  @Test
  void simulatorIsDevOnlyAndSmtpCanBeExplicitlySelected() {
    var config = new NotificationDeliveryConfiguration();
    var env = new MockEnvironment();
    env.setActiveProfiles("dev");
    var settings = new NotificationDeliveryConfiguration.SmtpSettings();
    assertThat(config.notificationEmailGateway(env, settings, id -> id))
        .isInstanceOf(EducationalNotificationEmailGateway.class);
    env.setProperty("notifications.email.mode", "smtp");
    assertThat(config.notificationEmailGateway(env, settings, id -> id))
        .isInstanceOf(SmtpNotificationEmailGateway.class);
    env.setProperty("notifications.email.mode", "simulated");
    env.setActiveProfiles("dev", "prod");
    assertThatThrownBy(() -> config.notificationEmailGateway(env, settings, id -> id))
        .isInstanceOf(IllegalStateException.class);
    env.setActiveProfiles("production");
    assertThatThrownBy(() -> config.notificationEmailGateway(env, settings, id -> id))
        .isInstanceOf(IllegalStateException.class);
  }
}
