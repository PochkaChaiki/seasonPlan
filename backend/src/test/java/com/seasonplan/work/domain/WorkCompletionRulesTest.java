package com.seasonplan.work.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.seasonplan.work.api.RequiredWorkFacts;
import com.seasonplan.work.api.TaskFacts;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class WorkCompletionRulesTest {
  @Test
  void completedLegacyWorkDoesNotRequireNewExecutionEvidence() {
    var completed =
        new TaskFacts(
            UUID.randomUUID(),
            UUID.randomUUID(),
            "Legacy",
            "",
            "water",
            null,
            MagicTaskStatus.COMPLETED,
            "WEATHER");
    var results = WorkCompletionRules.project(Set.of("WEATHER", "MIGRATION"), List.of(completed));
    assertThat(results)
        .contains(
            new RequiredWorkFacts(completed.id(), "WEATHER", true),
            new RequiredWorkFacts(null, "MIGRATION", false));
    assertThatThrownBy(() -> results.clear()).isInstanceOf(UnsupportedOperationException.class);
  }
}
