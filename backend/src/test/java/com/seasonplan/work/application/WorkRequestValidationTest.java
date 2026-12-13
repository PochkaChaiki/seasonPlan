package com.seasonplan.work.application;

import static org.assertj.core.api.Assertions.*;

import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.work.api.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class WorkRequestValidationTest {
  @Test
  void missingOperationIdentityIsValidationNotServerFailure() {
    assertThatThrownBy(
            () -> new ExecutionRequest(null, UUID.randomUUID(), ExecutionKind.COMPLETE, null))
        .isInstanceOf(DomainValidationException.class);
    assertThatThrownBy(
            () -> new ReplacementRequest(null, UUID.randomUUID(), UUID.randomUUID(), "fairy"))
        .isInstanceOf(DomainValidationException.class);
  }
}
