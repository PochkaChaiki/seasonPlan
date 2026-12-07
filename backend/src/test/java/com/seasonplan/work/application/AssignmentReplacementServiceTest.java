package com.seasonplan.work.application;

import com.seasonplan.work.api.*;
import com.seasonplan.work.application.port.*;
import com.seasonplan.identity.api.*;
import com.seasonplan.shared.domain.DomainValidationException;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.*;

class AssignmentReplacementServiceTest {
    @Test void missingProductionPolicyIsExplicitlyUnavailable() {
        var policy = new UnavailableAssignmentReplacementPolicy();
        assertThatThrownBy(() -> policy.require(new CurrentActor(UUID.randomUUID(), "coordinator", Set.of(ActorRole.TALENT_COORDINATOR))))
                .isInstanceOf(DomainValidationException.class).hasMessageContaining("validation");
        assertThat(policy.version()).isEqualTo("UNAVAILABLE");
    }
    @Test void participantFactsAreDetached() {
        var talents = new HashSet<>(Set.of("water"));
        var windows = new ArrayList<com.seasonplan.shared.domain.TimeWindow>();
        var facts = new ParticipantFacts("fairy", "Fairy", talents, windows);
        talents.clear(); windows.clear();
        assertThat(facts.talents()).containsExactly("water");
        assertThatThrownBy(() -> facts.talents().clear()).isInstanceOf(UnsupportedOperationException.class);
    }
}
