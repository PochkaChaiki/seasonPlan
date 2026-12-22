package com.seasonplan.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.seasonplan.reference.api.CalendarRequest;
import com.seasonplan.reference.api.MetricDefinition;
import com.seasonplan.response.domain.MagicIncident;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.Profiles;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;

class DevelopmentDefaultsTest {
  private MockEnvironment devEnvironment() throws Exception {
    var documents =
        new YamlPropertySourceLoader()
            .load("application", new ClassPathResource("application.yml"));
    var dev = documents.get(1);
    var env = new MockEnvironment();
    env.setActiveProfiles("dev");
    assertThat(
            env.acceptsProfiles(
                Profiles.of((String) dev.getProperty("spring.config.activate.on-profile"))))
        .isTrue();
    env.getPropertySources().addLast(dev);
    return env;
  }

  @Test
  void devDefaultsPinCompleteExecutionAndIncidentCatalogsAndAllowOverrides() throws Exception {
    var env = devEnvironment();
    var config = new LifecycleConfiguration();
    var beans = new org.springframework.beans.factory.support.DefaultListableBeanFactory();
    var deployment =
        config.deploymentExecutionRules(
            config.executionRules(
                env,
                beans.getBeanProvider(
                    com.seasonplan.reference.application.port.SeasonalCatalogPolicy.class)),
            config.incidentRuleProvider(env));
    var snapshot = deployment.snapshot();
    assertThat(snapshot.version()).isEqualTo("educational-v1");
    assertThat(snapshot.requiredEvents()).contains("LAUNCH_VALIDATED");
    for (var metric : MetricDefinition.requiredPlanMetrics()) {
      assertThat(snapshot.metrics()).containsKey(metric.key());
    }
    for (var type : MagicIncident.Type.values()) {
      assertThat(config.incidentRuleProvider(env).severityFor(type))
          .isEqualTo(MagicIncident.Severity.HIGH);
    }
    env.setProperty("seasonplan.execution-rules.version", "custom-v2");
    assertThat(deployment.snapshot().version()).isEqualTo("custom-v2");
  }

  @Test
  void devDefaultsAreNotActivatedWithProductionProfiles() throws Exception {
    var documents =
        new YamlPropertySourceLoader()
            .load("application", new ClassPathResource("application.yml"));
    var expression = (String) documents.get(1).getProperty("spring.config.activate.on-profile");
    var env = new MockEnvironment();
    for (String production : List.of("prod", "production")) {
      env.setActiveProfiles("dev", production);
      assertThat(env.acceptsProfiles(Profiles.of(expression))).isFalse();
    }
  }

  @Test
  void productionAliasNeverSelectsTheEducationalCalendar() {
    var env = new MockEnvironment();
    env.setActiveProfiles("dev", "production");
    var request = new CalendarRequest("SPRING", List.of(), List.of(), Map.of(), Map.of());
    assertThat(new LifecycleConfiguration().naturalCalendarService(env).validate(request))
        .isNotEmpty();
  }

  @Test
  void productionAliasRejectsEducationalReportingAndPollen() {
    var env = new MockEnvironment();
    env.setActiveProfiles("dev", "production");
    assertThat(new ReportingConfiguration().reportSequencingPolicy(env))
        .isInstanceOf(com.seasonplan.reporting.application.UnavailableReportPolicies.class);
    var settings =
        new PollenTreeIntegrationConfiguration.Settings(
            "fake",
            null,
            null,
            java.time.Duration.ofSeconds(2),
            java.time.Duration.ofSeconds(3),
            java.math.BigDecimal.TEN);
    assertThatThrownBy(
            () ->
                new PollenTreeIntegrationConfiguration()
                    .fakePollenTreeClient(settings, env, null, null, null))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void localCalendarNeedsNoReferenceProviderInDev() throws Exception {
    var env = devEnvironment();
    var beans = new org.springframework.beans.factory.support.DefaultListableBeanFactory();
    var client =
        new LifecycleConfiguration()
            .naturalCalendarService(
                env, beans.getBeanProvider(com.seasonplan.reference.api.ReferenceData.class));
    var request = new CalendarRequest("SPRING", List.of(), List.of(), Map.of(), Map.of());
    assertThat(client.assess(request).findings()).isEmpty();
    assertThat(client.assess(request).receipt()).isNull();
  }
}
