package com.seasonplan.work.domain;
import com.seasonplan.season.domain.SeasonPlanStatus;import org.junit.jupiter.api.Test;import java.time.Instant;import static org.assertj.core.api.Assertions.*;
class TaskDeadlineRulesTest {
 @Test void terminalWorkNeverNotifiesAndRepeatingDecisionsMustMoveForward(){assertThat(TaskDeadlineRules.terminal(MagicTaskStatus.COMPLETED,SeasonPlanStatus.ACTIVE)).isTrue();assertThat(TaskDeadlineRules.terminal(MagicTaskStatus.READY,SeasonPlanStatus.ARCHIVED)).isTrue();assertThat(TaskDeadlineRules.terminal(MagicTaskStatus.READY,SeasonPlanStatus.ACTIVE)).isFalse();assertThatThrownBy(()->TaskDeadlineRules.requireNextRun(false,Instant.EPOCH,Instant.EPOCH)).isInstanceOf(IllegalArgumentException.class);TaskDeadlineRules.requireNextRun(true,Instant.EPOCH,Instant.EPOCH);}
}
