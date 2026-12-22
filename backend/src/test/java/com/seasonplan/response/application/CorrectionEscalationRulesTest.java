package com.seasonplan.response.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.seasonplan.response.domain.CorrectionAction;
import com.seasonplan.response.domain.CorrectionEscalationRules;
import com.seasonplan.season.domain.SeasonPlanStatus;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class CorrectionEscalationRulesTest {
  @Test
  void terminalActionsNeverEscalateAndRepeatingDecisionsMustMoveForward() {
    assertThat(
            CorrectionEscalationRules.terminal(
                CorrectionAction.Status.DONE, SeasonPlanStatus.ACTIVE))
        .isTrue();
    assertThat(
            CorrectionEscalationRules.terminal(
                CorrectionAction.Status.OPEN, SeasonPlanStatus.COMPLETED))
        .isTrue();
    assertThat(
            CorrectionEscalationRules.terminal(
                CorrectionAction.Status.OPEN, SeasonPlanStatus.ACTIVE))
        .isFalse();
    assertThatThrownBy(
            () -> CorrectionEscalationRules.requireNextRun(false, Instant.EPOCH, Instant.EPOCH))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
