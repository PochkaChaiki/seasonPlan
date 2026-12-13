package com.seasonplan.work.domain;

import static org.assertj.core.api.Assertions.*;

import com.seasonplan.work.api.*;
import java.util.*;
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
