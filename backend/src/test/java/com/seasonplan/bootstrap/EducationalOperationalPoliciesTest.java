package com.seasonplan.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.reporting.api.ReportPolicyUnavailableException;
import com.seasonplan.reporting.application.port.ReportSequencingPolicy;
import com.seasonplan.ritual.api.RitualPolicyUnavailableException;
import com.seasonplan.ritual.application.port.RitualAuthority;
import com.seasonplan.season.api.SeasonFacts;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class EducationalOperationalPoliciesTest {
  private MockEnvironment environment(String... profiles) {
    MockEnvironment env = new MockEnvironment();
    env.setActiveProfiles(profiles);
    return env;
  }

  private RitualAuthority ritual(MockEnvironment env) throws Exception {
    return new LifecycleConfiguration().ritualAuthority(env);
  }

  private ReportSequencingPolicy reporting(MockEnvironment env) throws Exception {
    return new ReportingConfiguration().reportSequencingPolicy(env);
  }

  @Test
  void devEnablesVersionedRitualAndCombinedReportApproval() throws Exception {
    final var ritual = ritual(environment("dev"));
    var plan = mock(SeasonFacts.class);
    var actor = mock(CurrentActor.class);
    when(plan.id()).thenReturn(UUID.randomUUID());
    when(plan.materialRevision()).thenReturn(7L);
    when(actor.userId()).thenReturn(UUID.randomUUID());
    ritual.requireAvailable();
    var sanction = ritual.authorize(plan, actor);
    assertEquals(7, sanction.approvedRevision());
    assertFalse(sanction.sanctionId().isBlank());
    assertEquals(sanction, ritual.authorize(plan, actor));
    assertTrue(sanction.policyVersion().contains("educational"));
    var reporting = reporting(environment("dev"));
    assertTrue(reporting.version().contains("educational"));
    reporting.requireApproval(plan, null, actor);
  }

  @Test
  void completionRejectsStaleLaunchRevision() throws Exception {
    var policy = ritual(environment("test"));
    var plan = mock(SeasonFacts.class);
    var planId = UUID.randomUUID();
    when(plan.id()).thenReturn(planId);
    when(plan.materialRevision()).thenReturn(2L);
    var actor = new CurrentActor(UUID.randomUUID(), "coordinator", java.util.Set.of());
    var participant =
        new com.seasonplan.ritual.domain.RitualSession.Participant(
            "fairy", "lead", java.time.Instant.EPOCH);
    var session =
        com.seasonplan.ritual.domain.RitualSession.start(
            UUID.randomUUID(),
            planId,
            1,
            actor.userId().toString(),
            java.time.Instant.EPOCH,
            java.util.List.of(participant));
    var request = new com.seasonplan.ritual.api.RitualCommands.Start(UUID.randomUUID(), planId);
    var launch =
        new com.seasonplan.ritual.api.RitualCommands.Started(
            request,
            actor.userId().toString(),
            1,
            "sanction",
            "educational-ritual-authority-v1",
            com.seasonplan.ritual.api.RitualCommands.LaunchOutcome.STARTED,
            session);
    assertThrows(
        com.seasonplan.shared.domain.DomainValidationException.class,
        () -> policy.requireSuccessfulCompletion(plan, session, launch, actor));
    when(plan.materialRevision()).thenReturn(1L);
    assertEquals(
        "educational-ritual-authority-v1",
        policy.requireSuccessfulCompletion(plan, session, launch, actor));
  }

  @Test
  void productionAndDefaultProfilesRemainUnavailable() throws Exception {
    for (var env :
        new MockEnvironment[] {environment(), environment("prod"), environment("dev", "prod")}) {
      assertThrows(RitualPolicyUnavailableException.class, () -> ritual(env).requireAvailable());
      assertThrows(ReportPolicyUnavailableException.class, () -> reporting(env).version());
    }
  }
}
