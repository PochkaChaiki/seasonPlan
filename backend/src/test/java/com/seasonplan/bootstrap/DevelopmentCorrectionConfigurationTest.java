package com.seasonplan.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.LifecycleAccessPolicy;
import com.seasonplan.identity.api.LifecyclePermission;
import com.seasonplan.response.adapter.in.scheduling.CorrectionEscalationScheduler;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.FileSystemResource;
import org.springframework.scheduling.annotation.Scheduled;

class DevelopmentCorrectionConfigurationTest {
  @Test
  void devCorrectionOwnerCanReceiveAndChangeCorrectionsAndSchedulerIsIndependent()
      throws Exception {
    var sources =
        new YamlPropertySourceLoader()
            .load("application", new FileSystemResource("src/main/resources/application.yml"));
    var dev = sources.get(1);
    for (String metric : new String[] {"temperature", "humidity", "pollen_density"}) {
      String owner =
          (String) dev.getProperty("seasonplan.execution-rules.metrics." + metric + ".owner");
      assertThat(owner).isEqualTo("CLIMATE_BALANCER");
      ActorRole role = ActorRole.valueOf(owner);
      assertThatCode(
              () -> {
                LifecycleAccessPolicy.require(role, LifecyclePermission.CHANGE_CORRECTION);
                LifecycleAccessPolicy.requireCorrectionOwner(role, "user-id", owner);
              })
          .doesNotThrowAnyException();
    }
    assertThat(dev.getProperty("seasonplan.deadline-jobs.correction-enabled")).isEqualTo(true);
    assertThat(dev.getProperty("seasonplan.deadline-jobs.correction-delay-ms").toString())
        .isEqualTo("300000");
    assertThat(dev.getProperty("seasonplan.deadline-jobs.enabled")).isNull();
    assertThat(
            CorrectionEscalationScheduler.class
                .getMethod("poll")
                .getAnnotation(Scheduled.class)
                .fixedDelayString())
        .isEqualTo("${seasonplan.deadline-jobs.correction-delay-ms:60000}");
    String config =
        Files.readString(
            Path.of("src/main/java/com/seasonplan/bootstrap/DeadlineJobsConfiguration.java"));
    assertThat(config)
        .contains(
            "${seasonplan.deadline-jobs.correction-enabled:${seasonplan.deadli"
                + "ne-jobs.enabled:false}}")
        .contains(
            "${seasonplan.deadline-jobs.task-enabled:${seasonplan.deadline-jobs.enabled:false}}");
  }
}
