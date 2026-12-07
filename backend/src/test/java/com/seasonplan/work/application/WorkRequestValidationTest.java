package com.seasonplan.work.application;
import com.seasonplan.work.api.*;
import com.seasonplan.shared.domain.DomainValidationException;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
class WorkRequestValidationTest {
    @Test void missingOperationIdentityIsValidationNotServerFailure() {
        assertThatThrownBy(() -> new ExecutionRequest(null, UUID.randomUUID(), ExecutionKind.COMPLETE, null)).isInstanceOf(DomainValidationException.class);
        assertThatThrownBy(() -> new ReplacementRequest(null, UUID.randomUUID(), UUID.randomUUID(), "fairy")).isInstanceOf(DomainValidationException.class);
    }
}
