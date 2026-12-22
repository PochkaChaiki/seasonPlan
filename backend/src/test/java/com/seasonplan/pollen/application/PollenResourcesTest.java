package com.seasonplan.pollen.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.seasonplan.pollen.api.PollenResources.Amend;
import com.seasonplan.pollen.api.PollenResources.Estimate;
import com.seasonplan.shared.domain.DomainValidationException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PollenResourcesTest {
  @Test
  void calculationRejectsNonPositiveDemandAndUnversionedFormula() {
    assertThatThrownBy(() -> new Estimate(0, "formula-v1"))
        .isInstanceOf(DomainValidationException.class);
    assertThatThrownBy(() -> new Estimate(42, " ")).isInstanceOf(DomainValidationException.class);
    assertThat(new Estimate(42, "formula-v1").grams()).isEqualByComparingTo("42");
  }

  @Test
  void amendmentRequiresAnExplicitOperationKeyAndPositiveIntegerGrams() {
    assertThatThrownBy(() -> new Amend(null, UUID.randomUUID(), UUID.randomUUID(), 42, "new need"))
        .isInstanceOf(DomainValidationException.class);
    assertThatThrownBy(
            () -> new Amend(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 0, "new need"))
        .isInstanceOf(DomainValidationException.class);
  }
}
