package com.seasonplan.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class ArchitectureBoundaryTest {
  private static final Path ROOT = Path.of("src/main/java/com/seasonplan");

  @Test
  void domainSourcesDoNotDependOnFrameworksOrApplicationImplementations() throws Exception {
    try (var files = Files.walk(ROOT)) {
      for (Path file :
          files
              .filter(p -> p.toString().endsWith(".java") && normalized(p).contains("/domain/"))
              .toList()) {
        assertThat(Files.readString(file))
            .as(file.toString())
            .doesNotContain(
                "com.fasterxml.jackson",
                "org.springframework",
                "jakarta.",
                "java.sql",
                "java.net",
                ".application.",
                ".adapter.",
                "com.seasonplan.bootstrap");
      }
    }
  }

  @Test
  void applicationsAreFrameworkFreeAndDoNotDependOnConcreteAdapters() throws Exception {
    try (var files = Files.walk(ROOT)) {
      for (Path file :
          files
              .filter(
                  p -> p.toString().endsWith(".java") && normalized(p).contains("/application/"))
              .toList()) {
        assertThat(Files.readString(file))
            .as(file.toString())
            .doesNotContain(
                "org.springframework",
                "com.fasterxml.jackson",
                "jakarta.",
                "java.sql",
                "java.net",
                ".adapter.",
                "com.seasonplan.bootstrap");
      }
    }
  }

  @Test
  void lifecycleControllerDoesNotOwnApiModelDefinitions() {
    assertThat(
            com.seasonplan.workflows.adapter.in.web.LifecycleController.class.getDeclaredClasses())
        .isEmpty();
  }

  @Test
  void lifecycleControllerDependsOnPublicContractsAndPlanReadAccess() {
    assertThat(
            Arrays.stream(
                    com.seasonplan.workflows.adapter.in.web.LifecycleController.class
                        .getDeclaredFields())
                .map(java.lang.reflect.Field::getType)
                .toList())
        .containsExactlyInAnyOrder(
            com.seasonplan.season.api.SeasonPlanning.class,
            com.seasonplan.pollen.api.PollenOperations.class,
            com.seasonplan.work.api.WorkPreparation.class,
            com.seasonplan.identity.api.CurrentActorProvider.class,
            com.seasonplan.workflows.adapter.in.web.PlanReadAccess.class,
            com.seasonplan.work.api.WorkTaskQueries.class);
  }

  @Test
  void temporaryIntegrationsRemainOutsideTheCore() {
    assertThat(ROOT.resolve("reference/adapter/out/fake/AllowingNaturalCalendarClient.java"))
        .isRegularFile();
    assertThat(ROOT.resolve("pollen/adapter/out/fake/FakePollenTreeClient.java")).isRegularFile();
    assertThat(ROOT.resolve("reference/application/AllowingNaturalCalendarClient.java"))
        .doesNotExist();
    assertThat(ROOT.resolve("notification/application/NotificationService.java")).doesNotExist();
  }

  private static String normalized(Path path) {
    return path.toString().replace('\\', '/');
  }
}
