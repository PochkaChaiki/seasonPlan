package com.seasonplan.architecture;

import static com.seasonplan.identity.api.ActorRole.CHIEF_GUARDIAN;
import static com.seasonplan.identity.api.ActorRole.CLIMATE_BALANCER;
import static com.seasonplan.identity.api.ActorRole.FAIRY_PARTICIPANT;
import static com.seasonplan.identity.api.ActorRole.FAIRY_PLANNER;
import static com.seasonplan.identity.api.ActorRole.MAGIC_ANOMALY_CONTROLLER;
import static com.seasonplan.identity.api.ActorRole.POLLEN_GUARDIAN;
import static com.seasonplan.identity.api.ActorRole.TALENT_COORDINATOR;
import static com.seasonplan.identity.api.LifecyclePermission.APPROVE_PLAN;
import static com.seasonplan.identity.api.LifecyclePermission.APPROVE_REPORT;
import static com.seasonplan.identity.api.LifecyclePermission.ARCHIVE_PLAN;
import static com.seasonplan.identity.api.LifecyclePermission.ASSIGN_FAIRY;
import static com.seasonplan.identity.api.LifecyclePermission.CHANGE_CORRECTION;
import static com.seasonplan.identity.api.LifecyclePermission.COMPLETE_CHECKLIST;
import static com.seasonplan.identity.api.LifecyclePermission.CONFIRM_POLLEN;
import static com.seasonplan.identity.api.LifecyclePermission.CREATE_CORRECTION;
import static com.seasonplan.identity.api.LifecyclePermission.CREATE_DRAFT;
import static com.seasonplan.identity.api.LifecyclePermission.CREATE_TASK;
import static com.seasonplan.identity.api.LifecyclePermission.FINISH_RITUAL;
import static com.seasonplan.identity.api.LifecyclePermission.GENERATE_REPORT;
import static com.seasonplan.identity.api.LifecyclePermission.IMPORT_MEASUREMENTS;
import static com.seasonplan.identity.api.LifecyclePermission.MARK_RITUAL_READY;
import static com.seasonplan.identity.api.LifecyclePermission.OVERRIDE_SEVERITY;
import static com.seasonplan.identity.api.LifecyclePermission.RECORD_MEASUREMENT;
import static com.seasonplan.identity.api.LifecyclePermission.RECORD_POLLEN_CONSUMPTION;
import static com.seasonplan.identity.api.LifecyclePermission.RECORD_RITUAL_EVENT;
import static com.seasonplan.identity.api.LifecyclePermission.REGISTER_INCIDENT;
import static com.seasonplan.identity.api.LifecyclePermission.REJECT_POLLEN;
import static com.seasonplan.identity.api.LifecyclePermission.REOPEN_INCIDENT;
import static com.seasonplan.identity.api.LifecyclePermission.REQUEST_POLLEN;
import static com.seasonplan.identity.api.LifecyclePermission.RESOLVE_INCIDENT;
import static com.seasonplan.identity.api.LifecyclePermission.RETURN_PLAN;
import static com.seasonplan.identity.api.LifecyclePermission.START_RITUAL;
import static com.seasonplan.identity.api.LifecyclePermission.SUBMIT_PLAN;
import static com.seasonplan.identity.api.LifecyclePermission.UPDATE_DRAFT;
import static com.seasonplan.identity.api.LifecyclePermission.UPDATE_TASK;
import static com.seasonplan.identity.api.LifecyclePermission.VERIFY_PLAN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.ActorRole;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.identity.api.LifecycleAccessPolicy;
import com.seasonplan.identity.api.LifecyclePermission;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LifecyclePermissionMatrixTest {
  @Test
  void everyPermissionHasExactlyTheDocumentedRolesAndSelectionOrder() {
    Map<LifecyclePermission, List<ActorRole>> expected = new EnumMap<>(LifecyclePermission.class);
    for (var p : List.of(CREATE_DRAFT, UPDATE_DRAFT, SUBMIT_PLAN)) {
      expected.put(p, List.of(FAIRY_PLANNER));
    }
    for (var p :
        List.of(
            VERIFY_PLAN,
            APPROVE_PLAN,
            RETURN_PLAN,
            OVERRIDE_SEVERITY,
            APPROVE_REPORT,
            ARCHIVE_PLAN)) {
      expected.put(p, List.of(CHIEF_GUARDIAN));
    }
    expected.put(COMPLETE_CHECKLIST, List.of(TALENT_COORDINATOR, POLLEN_GUARDIAN));
    for (var p :
        List.of(
            MARK_RITUAL_READY,
            CREATE_TASK,
            UPDATE_TASK,
            ASSIGN_FAIRY,
            START_RITUAL,
            RECORD_RITUAL_EVENT,
            FINISH_RITUAL)) {
      expected.put(p, List.of(TALENT_COORDINATOR));
    }
    for (var p :
        List.of(REQUEST_POLLEN, CONFIRM_POLLEN, REJECT_POLLEN, RECORD_POLLEN_CONSUMPTION)) {
      expected.put(p, List.of(POLLEN_GUARDIAN));
    }
    for (var p : List.of(RECORD_MEASUREMENT, IMPORT_MEASUREMENTS)) {
      expected.put(p, List.of(CLIMATE_BALANCER));
    }
    for (var p : List.of(REGISTER_INCIDENT, CREATE_CORRECTION, RESOLVE_INCIDENT, REOPEN_INCIDENT)) {
      expected.put(p, List.of(CHIEF_GUARDIAN, MAGIC_ANOMALY_CONTROLLER, CLIMATE_BALANCER));
    }
    expected.put(
        CHANGE_CORRECTION,
        List.of(
            CHIEF_GUARDIAN,
            MAGIC_ANOMALY_CONTROLLER,
            CLIMATE_BALANCER,
            TALENT_COORDINATOR,
            FAIRY_PARTICIPANT));
    expected.put(GENERATE_REPORT, List.of(FAIRY_PLANNER, CHIEF_GUARDIAN));
    assertThat(expected.keySet()).containsExactlyInAnyOrder(LifecyclePermission.values());
    for (var entry : expected.entrySet()) {
      for (ActorRole role : ActorRole.values()) {
        if (entry.getValue().contains(role)) {
          assertThatCode(() -> LifecycleAccessPolicy.require(role, entry.getKey()))
              .doesNotThrowAnyException();
          var singleRole = new CurrentActor(UUID.randomUUID(), "single", Set.of(role));
          assertThat(LifecycleAccessPolicy.roleFor(singleRole, entry.getKey())).isEqualTo(role);
        } else {
          assertThatThrownBy(() -> LifecycleAccessPolicy.require(role, entry.getKey()))
              .isInstanceOf(AccessDeniedForRoleException.class);
          var singleRole = new CurrentActor(UUID.randomUUID(), "single", Set.of(role));
          assertThatThrownBy(() -> LifecycleAccessPolicy.roleFor(singleRole, entry.getKey()))
              .isInstanceOf(AccessDeniedForRoleException.class);
        }
      }
      var allRoles = new CurrentActor(UUID.randomUUID(), "multi", Set.of(ActorRole.values()));
      assertThat(LifecycleAccessPolicy.roleFor(allRoles, entry.getKey()))
          .isEqualTo(entry.getValue().get(0));
      var administratorOnly = new CurrentActor(UUID.randomUUID(), "admin", Set.of(), true);
      assertThatThrownBy(() -> LifecycleAccessPolicy.roleFor(administratorOnly, entry.getKey()))
          .isInstanceOf(AccessDeniedForRoleException.class);
    }
  }
}
