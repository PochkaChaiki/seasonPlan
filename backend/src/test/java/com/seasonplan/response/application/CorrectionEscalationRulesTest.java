package com.seasonplan.response.application;
import com.seasonplan.response.domain.CorrectionEscalationRules;import com.seasonplan.response.domain.CorrectionAction;import com.seasonplan.season.domain.SeasonPlanStatus;import org.junit.jupiter.api.Test;import java.time.Instant;import static org.assertj.core.api.Assertions.*;
class CorrectionEscalationRulesTest {
 @Test void terminalActionsNeverEscalateAndRepeatingDecisionsMustMoveForward(){assertThat(CorrectionEscalationRules.terminal(CorrectionAction.Status.DONE,SeasonPlanStatus.ACTIVE)).isTrue();assertThat(CorrectionEscalationRules.terminal(CorrectionAction.Status.OPEN,SeasonPlanStatus.COMPLETED)).isTrue();assertThat(CorrectionEscalationRules.terminal(CorrectionAction.Status.OPEN,SeasonPlanStatus.EMERGENCY)).isFalse();assertThatThrownBy(()->CorrectionEscalationRules.requireNextRun(false,Instant.EPOCH,Instant.EPOCH)).isInstanceOf(IllegalArgumentException.class);}
}
