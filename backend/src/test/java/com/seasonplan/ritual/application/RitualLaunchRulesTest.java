package com.seasonplan.ritual.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.seasonplan.ritual.api.RitualCommands.*;
import com.seasonplan.ritual.domain.*;
import com.seasonplan.season.api.SeasonFacts;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;

class RitualLaunchRulesTest {
  @Test
  void completionCannotUseAStaleApprovedRevision() {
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
