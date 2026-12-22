package com.seasonplan.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.seasonplan.pollen.api.PollenPolicyUnavailableException;
import com.seasonplan.pollen.application.EducationalPollenAmendmentPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class PollenAmendmentConfigurationTest {
  @Test
  void educationalFallbackIsRestrictedToNonProductionProfiles() {
    for (String profile : new String[] {"dev", "test"}) {
      assertThat(
              OperationalControlConfiguration.amendmentFallback(
                  new MockEnvironment().withProperty("spring.profiles.active", profile)))
          .isInstanceOf(EducationalPollenAmendmentPolicy.class);
    }
    for (String profile : new String[] {"", "prod", "production", "dev,prod", "test,production"}) {
      assertThatThrownBy(
              () ->
                  OperationalControlConfiguration.amendmentFallback(
                          new MockEnvironment().withProperty("spring.profiles.active", profile))
                      .decide(null, null, null, null, null))
          .isInstanceOf(PollenPolicyUnavailableException.class);
    }
  }
}
