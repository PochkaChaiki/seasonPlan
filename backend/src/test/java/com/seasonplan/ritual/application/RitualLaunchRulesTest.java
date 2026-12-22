package com.seasonplan.ritual.application;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.seasonplan.ritual.api.RitualCommands.LaunchOutcome;
import com.seasonplan.ritual.api.RitualCommands.Start;
import com.seasonplan.ritual.api.RitualCommands.Started;
import com.seasonplan.ritual.domain.RitualLaunchRules;
import com.seasonplan.ritual.domain.RitualSession;
import com.seasonplan.season.api.SeasonFacts;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RitualLaunchRulesTest {
  @Test
  void completionCannotUseStaleApprovedRevision() {
    UUID planId = UUID.randomUUID();
    var plan = mock(SeasonFacts.class);
    when(plan.id()).thenReturn(planId);
    when(plan.materialRevision()).thenReturn(5L);
    var session =
        RitualSession.start(
            UUID.randomUUID(),
            planId,
            1,
            "actor",
            Instant.EPOCH,
            List.of(new RitualSession.Participant("fairy", "lead", Instant.EPOCH)));
    var receipt =
        new Started(
            new Start(UUID.randomUUID(), planId),
            "actor",
            4,
            "sanction",
            "policy-v1",
            LaunchOutcome.STARTED,
            session);
    assertThatThrownBy(() -> RitualLaunchRules.requireCurrent(plan, session, receipt))
        .isInstanceOf(com.seasonplan.shared.domain.DomainValidationException.class);
  }
}
