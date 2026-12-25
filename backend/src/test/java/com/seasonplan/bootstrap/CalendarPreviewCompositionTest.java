package com.seasonplan.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.seasonplan.reference.api.CalendarEvidence;
import com.seasonplan.reference.api.CalendarRequest;
import com.seasonplan.reference.api.NaturalCalendarValidation;
import com.seasonplan.reference.api.ReferenceData;
import com.seasonplan.reference.api.ReferenceUnavailableException;
import com.seasonplan.reference.application.ReferenceDataService;
import com.seasonplan.reference.application.UnavailableCalendarEvidencePolicy;
import com.seasonplan.reference.application.port.CalendarEvidenceClient;
import com.seasonplan.reference.application.port.CalendarEvidencePolicy;
import com.seasonplan.reference.application.port.CalendarEvidenceRepository;
import com.seasonplan.shared.domain.TimeWindow;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;

class CalendarPreviewCompositionTest {
  private static final Instant NOW = Instant.parse("2027-01-01T11:00:00Z");
  private static final CalendarRequest REQUEST =
      new CalendarRequest(
          "SPRING",
          List.of("north"),
          List.of(
              new TimeWindow(
                  LocalDateTime.parse("2027-03-01T09:00:00"),
                  LocalDateTime.parse("2027-03-02T18:00:00"))),
          Map.of("calendarAllowed", "true"),
          Map.of("temperature", 12.0, "humidity", 60.0, "pollen_density", 1.0));

  private final CalendarEvidenceClient provider = mock(CalendarEvidenceClient.class);
  private final CalendarEvidenceRepository store = mock(CalendarEvidenceRepository.class);
  private final CalendarEvidencePolicy policy = mock(CalendarEvidencePolicy.class);

  @Test
  void onlyUnconfiguredDevAndTestUseMock() {
    for (String profile : List.of("dev", "test")) {
      var preview = calendar(false, policy, profile).preview(REQUEST);
      assertThat(preview.source()).isEqualTo(NaturalCalendarValidation.PreviewSource.MOCK);
      assertThat(preview.findings()).isEmpty();
    }
    for (String[] profiles :
        new String[][] {{}, {"prod"}, {"production"}, {"dev", "prod"}, {"test", "production"}}) {
      assertUnavailable(calendar(false, policy, profiles), "calendar-provider");
    }
    verifyNoInteractions(provider, policy, store);
  }

  @Test
  void configuredPreviewUsesProviderAndApprovedPolicyWithoutIssuingEvidence() {
    var result = evidence(REQUEST, NOW.minusSeconds(1), List.of("season window closed"));
    when(policy.version()).thenReturn("test-policy");
    when(provider.evaluate(REQUEST)).thenReturn(result);

    for (String profile : List.of("dev", "test", "prod")) {
      var preview = calendar(true, policy, profile).preview(REQUEST);
      assertThat(preview.source()).isEqualTo(NaturalCalendarValidation.PreviewSource.PROVIDER);
      assertThat(preview.findings()).containsExactly("season window closed");
    }
    org.mockito.Mockito.verify(policy, org.mockito.Mockito.times(3)).requireAcceptable(result, NOW);
    verifyNoInteractions(store);
  }

  @Test
  void devDoesNotFallBackWhenConfiguredProviderOrFreshnessFails() {
    var validation = calendar(true, new UnavailableCalendarEvidencePolicy(), "dev");
    assertUnavailable(validation, "calendar-freshness");
    verifyNoInteractions(provider, store);

    when(policy.version()).thenReturn("test-policy");
    when(provider.evaluate(REQUEST)).thenThrow(new IllegalStateException("private failure"));
    assertUnavailable(calendar(true, policy, "dev"), "calendar-provider");
    verifyNoInteractions(store);
  }

  @Test
  void previewRequiresVersionedFreshnessPolicyAndRejectsPolicyDenial() {
    var result = evidence(REQUEST, NOW.minusSeconds(1), List.of());
    when(policy.version()).thenReturn(" ", "test-policy");
    when(provider.evaluate(REQUEST)).thenReturn(result);
    var validation = calendar(true, policy, "prod");
    assertUnavailable(validation, "calendar-freshness");
    verifyNoInteractions(provider, store);

    doThrow(new IllegalArgumentException("private freshness failure"))
        .when(policy)
        .requireAcceptable(result, NOW);
    assertUnavailable(validation, "calendar-freshness");
    verifyNoInteractions(store);
  }

  @Test
  void mismatchedOrStaleProviderResultIsUnavailable() {
    when(policy.version()).thenReturn("test-policy");
    var different = new CalendarRequest("WINTER", List.of(), List.of(), Map.of(), Map.of());
    when(provider.evaluate(REQUEST))
        .thenReturn(
            evidence(different, NOW.minusSeconds(1), List.of()),
            evidence(REQUEST, NOW.minusSeconds(20), List.of()));
    var validation = calendar(true, policy, "prod", "test");
    assertUnavailable(validation, "calendar-provider");
    assertUnavailable(validation, "calendar-provider");
    verifyNoInteractions(store);
  }

  private NaturalCalendarValidation calendar(
      boolean configured, CalendarEvidencePolicy freshness, String... profiles) {
    var environment = new MockEnvironment();
    environment.setActiveProfiles(profiles);
    if (configured) {
      environment.setProperty("seasonplan.calendar.base-url", "https://example.invalid");
    }
    var references = new DefaultListableBeanFactory();
    references.registerSingleton(
        "referenceData",
        new ReferenceDataService(provider, store, freshness, Clock.fixed(NOW, ZoneOffset.UTC)));
    var configuration = new LifecycleConfiguration();
    return configuration.naturalCalendarValidation(
        configuration.naturalCalendarService(
            environment, references.getBeanProvider(ReferenceData.class)));
  }

  private static CalendarEvidence evidence(
      CalendarRequest request, Instant validFrom, List<String> findings) {
    return new CalendarEvidence(
        "calendar-v1-proposed",
        "rule-v1",
        "snapshot",
        request,
        validFrom,
        validFrom,
        validFrom.plusSeconds(10),
        findings);
  }

  private static void assertUnavailable(NaturalCalendarValidation validation, String capability) {
    assertThatThrownBy(() -> validation.preview(REQUEST))
        .isInstanceOfSatisfying(
            ReferenceUnavailableException.class,
            error -> assertThat(error.capability()).isEqualTo(capability));
  }
}
