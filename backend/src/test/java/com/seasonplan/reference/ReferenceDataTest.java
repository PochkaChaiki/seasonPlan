package com.seasonplan.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.seasonplan.reference.api.CalendarEvidence;
import com.seasonplan.reference.api.CalendarRequest;
import com.seasonplan.reference.application.ReferenceDataService;
import com.seasonplan.reference.application.UnavailableCalendarEvidencePolicy;
import com.seasonplan.reference.application.port.CalendarEvidencePolicy;
import com.seasonplan.reference.application.port.CalendarEvidenceRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ReferenceDataTest {
  @Test
  void missingApprovedFreshnessPolicyCannotAcceptOrPersistEvidence() {
    var store = mock(CalendarEvidenceRepository.class);
    var request = new CalendarRequest("SPRING", List.of("north"), List.of(), Map.of(), Map.of());
    var evidence =
        new CalendarEvidence(
            "calendar-v1-proposed",
            "r1",
            "s1",
            request,
            Instant.EPOCH,
            Instant.EPOCH,
            Instant.EPOCH.plusSeconds(100),
            List.of());
    var service =
        new ReferenceDataService(
            r -> evidence,
            store,
            new UnavailableCalendarEvidencePolicy(),
            Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
    assertThatThrownBy(() -> service.evaluate(request))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("calendar-freshness");
    verifyNoInteractions(store);
  }

  @Test
  void acceptedEvidenceRecordsVersionAndIsDetached() {
    var store = mock(CalendarEvidenceRepository.class);
    var request = new CalendarRequest("SPRING", List.of("north"), List.of(), Map.of(), Map.of());
    var evidence =
        new CalendarEvidence(
            "calendar-v1-proposed",
            "r1",
            "s1",
            request,
            Instant.EPOCH,
            Instant.EPOCH,
            Instant.EPOCH.plusSeconds(100),
            List.of());
    CalendarEvidencePolicy policy =
        new CalendarEvidencePolicy() {
          public String version() {
            return "test-fresh-v1";
          }

          public void requireAcceptable(CalendarEvidence value, Instant now) {
            value.requireScope(request, now);
          }
        };
    var service =
        new ReferenceDataService(
            r -> evidence, store, policy, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
    var receipt = service.evaluate(request);
    assertThat(receipt.policyVersion()).isEqualTo("test-fresh-v1");
    verify(store).insert(receipt);
    assertThat(service.validate(request)).isEmpty();
  }
}
