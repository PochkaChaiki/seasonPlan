package com.seasonplan.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.seasonplan.identity.api.UserReferenceQueries;
import com.seasonplan.work.application.EducationalTaskDeadlinePolicy;
import com.seasonplan.work.application.UnavailableTaskDeadlinePolicy;
import com.seasonplan.work.application.port.FairyAssignmentRepository;
import com.seasonplan.work.application.port.ParticipantAccountLink;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.FileSystemResource;
import org.springframework.mock.env.MockEnvironment;

class TaskDeadlineConfigurationTest {
  @Test
  void educationalPolicyRequiresDevOrTestWithoutProductionProfiles() {
    var config = new DeadlineJobsConfiguration();
    var assignments = mock(FairyAssignmentRepository.class);
    var accounts = mock(ParticipantAccountLink.class);
    var users = mock(UserReferenceQueries.class);
    for (String profile : new String[] {"dev", "test"}) {
      assertThat(
              config.taskDeadlinePolicy(
                  new MockEnvironment().withProperty("spring.profiles.active", profile),
                  assignments,
                  accounts,
                  users))
          .isInstanceOf(EducationalTaskDeadlinePolicy.class);
    }
    for (String profile : new String[] {"", "prod", "production", "dev,prod", "test,production"}) {
      assertThat(
              config.taskDeadlinePolicy(
                  new MockEnvironment().withProperty("spring.profiles.active", profile),
                  assignments,
                  accounts,
                  users))
          .isInstanceOf(UnavailableTaskDeadlinePolicy.class);
    }
    verifyNoInteractions(assignments, accounts, users);
  }

  @Test
  void onlyTheGuardedDevDocumentEnablesTaskPollingByDefault() throws Exception {
    var sources =
        new YamlPropertySourceLoader()
            .load("application", new FileSystemResource("src/main/resources/application.yml"));
    assertThat(sources.get(0).getProperty("seasonplan.deadline-jobs.task-enabled")).isNull();
    assertThat(sources.get(0).getProperty("seasonplan.deadline-jobs.enabled")).isNull();
    assertThat(sources.get(1).getProperty("spring.config.activate.on-profile"))
        .isEqualTo("dev & !prod & !production");
    assertThat(sources.get(1).getProperty("seasonplan.deadline-jobs.task-enabled")).isEqualTo(true);
    var condition =
        DeadlineJobsConfiguration.class
            .getDeclaredMethod(
                "taskDeadlineScheduler", com.seasonplan.work.application.TaskDeadlineService.class)
            .getAnnotation(
                org.springframework.boot.autoconfigure.condition.ConditionalOnExpression.class);
    assertThat(condition.value())
        .isEqualTo(
            "${seasonplan.deadline-jobs.task-enabled:${seasonplan.deadline-jobs.enabled:false}}");
  }
}
