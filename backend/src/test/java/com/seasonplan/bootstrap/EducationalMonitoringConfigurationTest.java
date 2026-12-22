package com.seasonplan.bootstrap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.seasonplan.monitoring.api.MetricPolicyUnavailableException;
import com.seasonplan.response.adapter.out.configuration.ConfiguredIncidentRuleProvider;
import com.seasonplan.response.api.ResponseCommands;
import com.seasonplan.response.api.ResponsePolicyUnavailableException;
import com.seasonplan.response.application.EducationalCorrectionEscalationPolicy;
import com.seasonplan.response.domain.MagicIncident;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class EducationalMonitoringConfigurationTest {
  private MockEnvironment env(String... profiles) {
    var env = new MockEnvironment();
    env.setActiveProfiles(profiles);
    return env;
  }

  @Test
  void onlyEducationalProfilesEnablePolicies() {
    for (var profile : List.of("dev", "test")) {
      var env = env(profile);
      var lifecycle = new LifecycleConfiguration();
      lifecycle.metricAssessmentPolicy(env).requireAvailable();
      var policy = lifecycle.responseOperationPolicy(env, new ConfiguredIncidentRuleProvider(env));
      policy.requireAvailable();
      var command =
          new ResponseCommands.Command(
              UUID.randomUUID(),
              UUID.randomUUID(),
              ResponseCommands.Kind.REGISTER,
              null,
              null,
              MagicIncident.Type.CLIMATE,
              null,
              "cause",
              "effect",
              null,
              null,
              null,
              null,
              null);
      assertEquals(
          MagicIncident.Severity.MEDIUM,
          policy.evaluate(command, null, List.of(), List.of(), null).registrationSeverity());
      assertInstanceOf(
          EducationalCorrectionEscalationPolicy.class,
          new DeadlineJobsConfiguration().correctionEscalationPolicy(env));
    }
    for (var env :
        List.of(
            env(), env("prod"), env("production"), env("dev", "prod"), env("test", "production"))) {
      assertThrows(
          MetricPolicyUnavailableException.class,
          () -> new LifecycleConfiguration().metricAssessmentPolicy(env).requireAvailable());
      assertThrows(
          ResponsePolicyUnavailableException.class,
          () ->
              new LifecycleConfiguration()
                  .responseOperationPolicy(env, new ConfiguredIncidentRuleProvider(env))
                  .requireAvailable());
      assertFalse(
          new DeadlineJobsConfiguration().correctionEscalationPolicy(env)
              instanceof EducationalCorrectionEscalationPolicy);
    }
  }
}
