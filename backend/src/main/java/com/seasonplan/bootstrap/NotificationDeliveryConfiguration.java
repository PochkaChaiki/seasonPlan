package com.seasonplan.bootstrap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.identity.api.RecipientDirectory;
import com.seasonplan.identity.api.UserReferenceQueries;
import com.seasonplan.notification.adapter.out.mail.ConfiguredNotificationRecipientResolver;
import com.seasonplan.notification.adapter.out.mail.SmtpNotificationEmailGateway;
import com.seasonplan.notification.adapter.out.persistence.JdbcNotificationDeliveryGateway;
import com.seasonplan.notification.adapter.out.persistence.JdbcNotificationDeliveryWorker;
import com.seasonplan.notification.api.NotificationDeliveryGateway;
import com.seasonplan.notification.api.NotificationInboxQueries;
import com.seasonplan.notification.api.NotificationRecipientDirectory;
import com.seasonplan.notification.api.NotificationRecipientResolver;
import com.seasonplan.notification.application.NotificationInboxService;
import com.seasonplan.notification.application.port.NotificationInboxRepository;
import com.seasonplan.workflows.application.IdentityNotificationRecipientDirectory;
import java.time.Clock;
import java.util.Map;
import java.util.Properties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.transaction.PlatformTransactionManager;

/** Spring wiring for notification delivery. */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(NotificationDeliveryConfiguration.SmtpSettings.class)
public class NotificationDeliveryConfiguration {
  @Bean
  @ConditionalOnMissingBean(NotificationRecipientResolver.class)
  NotificationRecipientResolver notificationRecipientResolver(SmtpSettings settings) {
    return new ConfiguredNotificationRecipientResolver(settings.getRecipients());
  }

  @Bean
  @ConditionalOnMissingBean(
      com.seasonplan.notification.application.port.NotificationEmailGateway.class)
  com.seasonplan.notification.application.port.NotificationEmailGateway notificationEmailGateway(
      org.springframework.core.env.Environment environment,
      SmtpSettings settings,
      NotificationRecipientResolver recipients) {
    boolean dev =
        environment.acceptsProfiles(
            org.springframework.core.env.Profiles.of("dev & !prod & !production"));
    String mode = environment.getProperty("notifications.email.mode", dev ? "simulated" : "smtp");
    if ("simulated".equals(mode) && dev) {
      return new com.seasonplan.notification.adapter.out.fake.EducationalNotificationEmailGateway();
    }
    if (!"smtp".equals(mode)) {
      throw new IllegalStateException("Invalid or unavailable notification email mode");
    }
    return new SmtpNotificationEmailGateway(
        () -> settings.configured() ? createSmtpSender(settings) : null,
        recipients,
        settings.getFrom());
  }

  @Bean
  @ConditionalOnMissingBean(NotificationDeliveryGateway.class)
  NotificationDeliveryGateway notificationDeliveryGateway(
      JdbcTemplate jdbc,
      com.seasonplan.notification.application.port.NotificationEmailGateway email) {
    return new JdbcNotificationDeliveryGateway(jdbc, email);
  }

  @Bean
  NotificationRecipientDirectory notificationRecipientDirectory(
      RecipientDirectory roles, UserReferenceQueries users) {
    return new IdentityNotificationRecipientDirectory(roles, users);
  }

  @Bean
  NotificationInboxQueries notificationInboxQueries(
      NotificationInboxRepository inbox, NotificationRecipientDirectory recipients) {
    return new NotificationInboxService(inbox, recipients);
  }

  @Bean
  JdbcNotificationDeliveryWorker notificationDeliveryWorker(
      JdbcTemplate jdbc,
      ObjectMapper mapper,
      NotificationDeliveryGateway gateway,
      NotificationRecipientDirectory recipients,
      PlatformTransactionManager manager,
      Clock clock) {
    return new JdbcNotificationDeliveryWorker(jdbc, mapper, gateway, recipients, manager, clock);
  }

  /** Creates the SMTP sender. */
  public static JavaMailSenderImpl createSmtpSender(SmtpSettings settings) {
    JavaMailSenderImpl sender = new JavaMailSenderImpl();
    sender.setHost(settings.getHost());
    sender.setPort(settings.getPort());
    sender.setUsername(settings.getUsername());
    sender.setPassword(settings.getPassword());
    Properties properties = sender.getJavaMailProperties();
    properties.setProperty("mail.smtp.starttls.enable", "true");
    properties.setProperty("mail.smtp.starttls.required", "true");
    properties.setProperty("mail.smtp.ssl.checkserveridentity", "true");
    properties.setProperty("mail.smtp.ssl.protocols", "TLSv1.3 TLSv1.2");
    properties.setProperty("mail.smtp.auth", "true");
    properties.setProperty("mail.smtp.connectiontimeout", "3000");
    properties.setProperty("mail.smtp.timeout", "3000");
    properties.setProperty("mail.smtp.writetimeout", "3000");
    return sender;
  }

  /** Configuration values for SMTP. */
  @ConfigurationProperties(prefix = "notifications.smtp")
  public static class SmtpSettings {
    private String host;
    private int port = 587;
    private String username;
    private String password;
    private String from;
    private Map<String, String> recipients = Map.of();

    public String getHost() {
      return host;
    }

    public void setHost(String host) {
      this.host = host;
    }

    public int getPort() {
      return port;
    }

    public void setPort(int port) {
      this.port = port;
    }

    public String getUsername() {
      return username;
    }

    public void setUsername(String username) {
      this.username = username;
    }

    public String getPassword() {
      return password;
    }

    public void setPassword(String password) {
      this.password = password;
    }

    public String getFrom() {
      return from;
    }

    public void setFrom(String from) {
      this.from = from;
    }

    public Map<String, String> getRecipients() {
      return recipients;
    }

    public void setRecipients(Map<String, String> recipients) {
      this.recipients = recipients;
    }

    boolean configured() {
      return host != null
          && !host.isBlank()
          && port > 0
          && port <= 65535
          && username != null
          && !username.isBlank()
          && password != null
          && !password.isBlank()
          && from != null
          && !from.isBlank();
    }
  }
}
