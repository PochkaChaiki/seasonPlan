package com.seasonplan.pollen.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.pollen.api.PollenResources.Calculate;
import com.seasonplan.pollen.api.PollenResources.DemandInput;
import com.seasonplan.pollen.api.PollenResources.Estimate;
import com.seasonplan.pollen.application.port.PollenDemandReceipts;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonFacts;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.season.domain.SeasonPlanStatus;
import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.shared.domain.SeasonSchedule;
import com.seasonplan.shared.domain.TimeWindow;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class EducationalPollenDemandPolicyTest {
  private final EducationalPollenDemandPolicy policy = new EducationalPollenDemandPolicy();

  private SeasonFacts plan(String season, String multiplier, SeasonPlanStatus status) {
    var start = LocalDateTime.parse("2026-03-01T10:00:00");
    var launch = new TimeWindow(start, start.plusMinutes(90).plusNanos(180_000_000));
    var params =
        multiplier == null ? Map.<String, String>of() : Map.of("phenomenonMultiplier", multiplier);
    return new SeasonFacts(
        UUID.randomUUID(),
        season,
        List.of("a", "b"),
        List.of(launch),
        params,
        Map.of(),
        status,
        null,
        List.of(),
        "a",
        "a",
        Instant.EPOCH,
        Instant.EPOCH,
        List.of(),
        null,
        1,
        UUID.randomUUID(),
        new SeasonSchedule(launch, launch, launch));
  }

  private Estimate calculate(String season, String multiplier) {
    return policy.calculate(
        new DemandInput(plan(season, multiplier, SeasonPlanStatus.SUBMITTED), List.of()), null);
  }

  @Test
  void usesSeasonRatesExactDurationAndHalfUp() {
    assertThat(calculate("SPRING", "1").grams()).isEqualByComparingTo("30.001");
    assertThat(calculate("SUMMER", "1").grams()).isEqualByComparingTo("36.001");
    assertThat(calculate("AUTUMN", "1").grams()).isEqualByComparingTo("24.001");
    assertThat(calculate("WINTER", "1").grams()).isEqualByComparingTo("45.002");
    assertThat(calculate("SPRING", "1").policyVersion()).isEqualTo("educational-pollen-demand-v1");
  }

  @Test
  void defaultsMissingMultiplierToOneAndRejectsInvalidValues() {
    assertThat(calculate("SPRING", null).grams()).isEqualByComparingTo("30.001");
    for (String value : List.of("0", "-1", "NaN", "")) {
      assertThatThrownBy(() -> calculate("SPRING", value))
          .isInstanceOf(DomainValidationException.class);
    }
    assertThatThrownBy(() -> calculate("UNKNOWN", "1"))
        .isInstanceOf(DomainValidationException.class);
  }

  @Test
  void calculationAllowsOnlyNonterminalSubmittedOrLaterStates() {
    var seasons = mock(SeasonQueries.class);
    var receipts = mock(PollenDemandReceipts.class);
    var tx =
        new CommandTransaction() {
          public <T> T execute(UUID id, Supplier<T> action) {
            return action.get();
          }

          public <T> T create(Supplier<T> action) {
            return action.get();
          }
        };
    var service =
        new PollenResourcesService(
            null,
            receipts,
            List::of,
            policy,
            null,
            seasons,
            tx,
            mock(AuditTrail.class),
            Clock.systemUTC());
    var actor = new CurrentActor(UUID.randomUUID(), "guardian", Set.of(ActorRole.POLLEN_GUARDIAN));
    for (var status : SeasonPlanStatus.values()) {
      var plan = plan("SPRING", "1", status);
      when(seasons.get(plan.id())).thenReturn(plan);
      var command = new Calculate(UUID.randomUUID(), plan.id(), 1);
      if (EnumSet.of(
              SeasonPlanStatus.SUBMITTED,
              SeasonPlanStatus.VERIFIED,
              SeasonPlanStatus.APPROVED,
              SeasonPlanStatus.RITUAL_READY,
              SeasonPlanStatus.ACTIVE)
          .contains(status)) {
        assertThat(service.calculate(command, actor).estimate().grams())
            .isEqualByComparingTo("30.001");
      } else {
        assertThatThrownBy(() -> service.calculate(command, actor))
            .isInstanceOf(DomainValidationException.class);
      }
    }
  }

  @Test
  void estimateJsonRetainsDecimalsAndAcceptsLegacyInteger() throws Exception {
    var mapper = new ObjectMapper();
    var estimate = new Estimate(new BigDecimal("30.001"), "v1");
    assertThat(mapper.readValue(mapper.writeValueAsString(estimate), Estimate.class))
        .isEqualTo(estimate);
    assertThat(mapper.readValue("{\"grams\":42,\"policyVersion\":\"v1\"}", Estimate.class).grams())
        .isEqualByComparingTo("42");
  }
}
