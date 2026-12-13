package com.seasonplan.reference;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.seasonplan.reference.api.*;
import com.seasonplan.reference.application.*;
import com.seasonplan.reference.application.port.*;
import java.time.*;
import java.util.*;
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
