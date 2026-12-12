package com.seasonplan.season.domain;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ReservationRejectionPolicyTest {
    @Test void rejectionDoesNotReturnVerifiedPlanToDraft() {
        var plan = mock(SeasonPlan.class);
        when(plan.materialRevision()).thenReturn(1L);
        when(plan.status()).thenReturn(SeasonPlanStatus.VERIFIED);
        assertThat(SeasonPlanPolicy.canReturnForReservationRejection(plan, 1L)).isFalse();
    }
}
