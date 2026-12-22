package com.seasonplan.work.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.work.api.ParticipantFacts;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AssignmentReplacementServiceTest {
  @Test
  void missingProductionPolicyIsExplicitlyUnavailable() {
    var policy = new UnavailableAssignmentReplacementPolicy();
    assertThatThrownBy(
            () ->
                policy.require(
                    new CurrentActor(
                        UUID.randomUUID(), "coordinator", Set.of(ActorRole.TALENT_COORDINATOR))))
        .isInstanceOf(DomainValidationException.class)
        .hasMessageContaining("validation");
    assertThat(policy.version()).isEqualTo("UNAVAILABLE");
  }

  @Test
  void participantFactsAreDetached() {
    var talents = new HashSet<>(Set.of("water"));
    var windows = new ArrayList<com.seasonplan.shared.domain.TimeWindow>();
    var facts = new ParticipantFacts("fairy", "Fairy", talents, windows);
    talents.clear();
    windows.clear();
    assertThat(facts.talents()).containsExactly("water");
    assertThatThrownBy(() -> facts.talents().clear())
        .isInstanceOf(UnsupportedOperationException.class);
  }
}
