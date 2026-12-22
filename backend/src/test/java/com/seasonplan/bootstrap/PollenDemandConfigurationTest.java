package com.seasonplan.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.seasonplan.pollen.api.PollenPolicyUnavailableException;
import com.seasonplan.pollen.application.EducationalPollenDemandPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class PollenDemandConfigurationTest {
  @Test
  void educationalPolicyIsLimitedToDevAndTestWithoutProduction() {
    for (String profile : new String[] {"dev", "test"}) {
      assertThat(
              OperationalControlConfiguration.demandFallback(
                  new MockEnvironment().withProperty("spring.profiles.active", profile)))
          .isInstanceOf(EducationalPollenDemandPolicy.class);
    }
    for (String profiles : new String[] {"", "prod", "production", "dev,prod", "test,production"}) {
      var policy =
          OperationalControlConfiguration.demandFallback(
              new MockEnvironment().withProperty("spring.profiles.active", profiles));
      assertThatThrownBy(() -> policy.calculate(null, null))
          .isInstanceOf(PollenPolicyUnavailableException.class);
    }
  }
}
