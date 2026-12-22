package com.seasonplan.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ImmutableCommandContractTest {
  private final Set<Type> visited = new HashSet<>();

  @Test
  void publicCommandsNeverExposeMutableAggregatesEvenThroughNestedGenerics() {
    for (Class<?> api :
        List.of(
            com.seasonplan.season.api.SeasonPlanning.class,
            com.seasonplan.work.api.WorkPreparation.class,
            com.seasonplan.work.api.AssignmentParticipation.class,
            com.seasonplan.work.api.AssignmentReplanning.class,
            com.seasonplan.work.api.ParticipantProvisioning.class,
            com.seasonplan.work.api.ParticipantQueries.class,
            com.seasonplan.work.api.WorkTaskQueries.class,
            com.seasonplan.work.api.WorkExecution.class,
            com.seasonplan.pollen.api.PollenOperations.class,
            com.seasonplan.pollen.api.PollenResources.class,
            com.seasonplan.season.api.OperationalSeasonControl.class,
            com.seasonplan.season.api.SeasonApprovalEvidence.class,
            com.seasonplan.season.api.ReservationRejection.class,
            com.seasonplan.reporting.api.ApprovedReportEvidence.class,
            com.seasonplan.ritual.api.RitualCommands.class,
            com.seasonplan.monitoring.api.MetricIngestion.class,
            com.seasonplan.response.api.ResponseCommands.class,
            com.seasonplan.reporting.api.SeasonReporting.class,
            com.seasonplan.reference.api.ReferenceData.class)) {
      for (Method method : api.getMethods()) {
        check(method.getGenericReturnType());
        for (Type input : method.getGenericParameterTypes()) {
          check(input);
        }
      }
    }
  }

  @Test
  void boundedReadContractsDoNotExposeMutableAggregatesThroughPages() {
    for (Class<?> api :
        List.of(
            com.seasonplan.season.api.SeasonBrowseQueries.class,
            com.seasonplan.monitoring.api.MetricHistoryQueries.class,
            com.seasonplan.pollen.api.LocalPollenQueries.class,
            com.seasonplan.response.api.IncidentQueries.class,
            com.seasonplan.response.api.ResponseHistoryQueries.class,
            com.seasonplan.reporting.api.ReportHistoryQueries.class,
            com.seasonplan.audit.api.AuditQueries.class,
            com.seasonplan.workflows.application.SeasonDashboard.class)) {
      for (Method method : api.getMethods()) {
        check(method.getGenericReturnType());
      }
    }
  }

  @Test
  void checklistCompletionReturnsItsCommandSnapshotWithoutSecondRead() throws Exception {
    assertThat(
            com.seasonplan.season.api.SeasonPlanning.class
                .getMethod(
                    "completeItem",
                    UUID.class,
                    String.class,
                    com.seasonplan.identity.api.ActorRole.class,
                    String.class)
                .getReturnType())
        .isEqualTo(com.seasonplan.season.api.SeasonFacts.class);
    String source =
        Files.readString(
            Path.of(
                "src/main/java/com/seasonplan/workflows/adapter/in/web/LifecycleController.java"));
    String method =
        source.substring(
            source.indexOf("public SeasonPlanResponse completeReadinessChecklistItem"),
            source.indexOf("@PostMapping(\"/season-plans/{id}/pollen-reservations\")"));
    assertThat(method).doesNotContain("seasonPlanService.get(");
  }

  private void check(Type type) {
    if (!visited.add(type)) {
      return;
    }
    if (type instanceof ParameterizedType generic) {
      check(generic.getRawType());
      for (Type argument : generic.getActualTypeArguments()) {
        check(argument);
      }
    } else if (type instanceof Class<?> value) {
      assertThat(value.getSimpleName())
          .isNotIn(
              "SeasonPlan", "MagicTask", "FairyAssignment", "PollenReservation", "ChecklistItem");
      if (value.isArray()) {
        check(value.getComponentType());
      }
      if (value.isRecord()) {
        for (var component : value.getRecordComponents()) {
          check(component.getGenericType());
        }
      }
    }
  }

  @Test
  void httpMappersUseOnlyImmutableCommandContracts() throws Exception {
    for (String name :
        List.of(
            "LifecycleController",
            "SeasonControlController",
            "PollenResourceController",
            "AssignmentRequest",
            "ChecklistItemResponse",
            "DecisionRequest",
            "FairyAssignmentResponse",
            "MagicTaskRequest",
            "MagicTaskResponse",
            "PollenReservationResponse",
            "ReadinessResponse",
            "ReservationDecisionRequest",
            "ReservationRequest",
            "SeasonPlanRequest",
            "SeasonPlanResponse",
            "TaskStatusGroupRequest")) {
      assertThat(
              Files.readString(
                  Path.of(
                      "src/main/java/com/seasonplan/workflows/adapter/in/web/" + name + ".java")))
          .doesNotContain(
              "import com.seasonplan.season.domain.SeasonPlan;",
              "import com.seasonplan.work.domain.MagicTask;",
              "import com.seasonplan.work.domain.FairyAssignment;",
              "import com.seasonplan.pollen.domain.PollenReservation;");
    }
  }
}
