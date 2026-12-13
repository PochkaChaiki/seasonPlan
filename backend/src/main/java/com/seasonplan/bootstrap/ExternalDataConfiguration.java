package com.seasonplan.bootstrap;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.reference.adapter.out.http.RestNaturalCalendarClient;
import com.seasonplan.reference.adapter.out.persistence.JdbcCalendarEvidenceRepository;
import com.seasonplan.reference.api.ReferenceData;
import com.seasonplan.reference.application.*;
import com.seasonplan.reference.application.port.*;
import com.seasonplan.shared.http.TrustedJsonClient;
import java.net.URI;
import java.time.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
public class ExternalDataConfiguration {
  @Bean
  @ConditionalOnMissingBean(CalendarEvidencePolicy.class)
  CalendarEvidencePolicy calendarEvidencePolicy() {
    return new UnavailableCalendarEvidencePolicy();
  }

  @Bean
  CalendarEvidenceRepository calendarEvidenceRepository(JdbcTemplate jdbc, ObjectMapper json) {
    return new JdbcCalendarEvidenceRepository(jdbc, json);
  }

  @Bean
  CalendarEvidenceClient calendarEvidenceClient(Environment env, ObjectMapper json, Clock clock) {
    String origin = env.getProperty("seasonplan.calendar.base-url");
    if (origin == null || origin.isBlank())
      return request -> {
        throw new IllegalStateException("calendar provider unavailable");
      };
    return new RestNaturalCalendarClient(
        new TrustedJsonClient(
            URI.create(origin),
            env.getRequiredProperty("seasonplan.calendar.api-key"),
            Duration.ofMillis(env.getProperty("seasonplan.calendar.timeout-ms", Long.class, 3000L)),
            env.getProperty("seasonplan.calendar.max-body-bytes", Integer.class, 262144),
            json),
        clock);
  }

  @Bean
  ReferenceData referenceData(
      CalendarEvidenceClient client,
      CalendarEvidenceRepository store,
      CalendarEvidencePolicy policy,
      Clock clock) {
    return new ReferenceDataService(client, store, policy, clock);
  }
}
