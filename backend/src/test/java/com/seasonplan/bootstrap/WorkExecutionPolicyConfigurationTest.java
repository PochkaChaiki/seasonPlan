package com.seasonplan.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.seasonplan.work.application.EducationalWorkExecutionPolicy;
import com.seasonplan.work.application.UnavailableWorkExecutionPolicy;
import com.seasonplan.work.application.port.FairyAssignmentRepository;
import com.seasonplan.work.application.port.ParticipantAccountLink;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class WorkExecutionPolicyConfigurationTest {
  @Test
  void educationalPolicyRequiresDevOrTestAndNoProductionProfile() {
    var config = new LifecycleConfiguration();
    var accounts = mock(ParticipantAccountLink.class);
    var assignments = mock(FairyAssignmentRepository.class);
    for (String profile : new String[] {"dev", "test"}) {
      assertThat(
              config.workExecutionPolicy(
                  new MockEnvironment().withProperty("spring.profiles.active", profile),
                  accounts,
                  assignments))
          .isInstanceOf(EducationalWorkExecutionPolicy.class);
    }
    for (String profile : new String[] {"prod", "production", "dev,prod", "test,production", ""}) {
      assertThat(
              config.workExecutionPolicy(
                  new MockEnvironment().withProperty("spring.profiles.active", profile),
                  accounts,
                  assignments))
          .isInstanceOf(UnavailableWorkExecutionPolicy.class);
    }
  }
}
