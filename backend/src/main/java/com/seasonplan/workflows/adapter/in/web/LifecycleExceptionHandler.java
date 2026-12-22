package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.pollen.api.PollenTreeUnavailableException;
import com.seasonplan.shared.application.NotFoundException;
import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.work.api.ParticipantProvisionConflictException;
import java.sql.SQLException;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Converts lifecycle exception into an application response. */
@RestControllerAdvice
public class LifecycleExceptionHandler {
  @ExceptionHandler(com.seasonplan.season.api.OperationalPolicyUnavailableException.class)
  ResponseEntity<Map<String, Object>> unavailableOperationalPolicy(
      com.seasonplan.season.api.OperationalPolicyUnavailableException error) {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .body(Map.of("code", "OPERATIONAL_POLICY_UNAVAILABLE", "policy", error.policy()));
  }

  @ExceptionHandler(com.seasonplan.pollen.api.PollenPolicyUnavailableException.class)
  ResponseEntity<Map<String, Object>> unavailablePollenPolicy(
      com.seasonplan.pollen.api.PollenPolicyUnavailableException error) {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .body(Map.of("code", "POLLEN_POLICY_UNAVAILABLE", "policy", error.policy()));
  }

  @ExceptionHandler(com.seasonplan.season.api.PlanningPolicyUnavailableException.class)
  ResponseEntity<Map<String, Object>> unavailablePlanningPolicy(
      com.seasonplan.season.api.PlanningPolicyUnavailableException error) {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .body(
            Map.of(
                "code",
                "PLANNING_POLICY_UNAVAILABLE",
                "policy",
                error.policy(),
                "message",
                error.getMessage()));
  }

  @ExceptionHandler(PlanEditPrecondition.class)
  ResponseEntity<Map<String, Object>> invalidPlanEditPrecondition(PlanEditPrecondition error) {
    return ResponseEntity.status(error.status)
        .body(Map.of("code", error.code, "message", error.getMessage()));
  }

  @ExceptionHandler(com.seasonplan.season.api.StalePlanEditException.class)
  ResponseEntity<Map<String, Object>> stalePlanEdit(
      com.seasonplan.season.api.StalePlanEditException error) {
    return ResponseEntity.status(HttpStatus.PRECONDITION_FAILED)
        .body(Map.of("code", "PLAN_EDIT_TOKEN_STALE", "message", error.getMessage()));
  }

  @ExceptionHandler(com.seasonplan.reporting.api.ReportPolicyUnavailableException.class)
  ResponseEntity<Map<String, Object>> reportPolicyUnavailable(
      com.seasonplan.reporting.api.ReportPolicyUnavailableException error) {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .body(
            Map.of(
                "code", "REPORT_POLICY_UNAVAILABLE", "message", "Approved report policy required"));
  }

  @ExceptionHandler(com.seasonplan.monitoring.api.MetricPolicyUnavailableException.class)
  ResponseEntity<Map<String, Object>> metricPolicyUnavailable(
      com.seasonplan.monitoring.api.MetricPolicyUnavailableException error) {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .body(
            Map.of(
                "message",
                "Metric policy unavailable",
                "code",
                "METRIC_POLICY_UNAVAILABLE",
                "policy",
                "metric-assessment-v1"));
  }

  @ExceptionHandler(com.seasonplan.response.api.ResponsePolicyUnavailableException.class)
  ResponseEntity<Map<String, Object>> responsePolicyUnavailable(
      com.seasonplan.response.api.ResponsePolicyUnavailableException error) {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .body(
            Map.of(
                "message",
                "Response policy unavailable",
                "code",
                "RESPONSE_POLICY_UNAVAILABLE",
                "policy",
                "manual-response-v1"));
  }

  @ExceptionHandler(com.seasonplan.ritual.api.RitualPolicyUnavailableException.class)
  ResponseEntity<Map<String, Object>> ritualPolicyUnavailable(
      com.seasonplan.ritual.api.RitualPolicyUnavailableException error) {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .body(
            Map.of(
                "message",
                "Ritual authority policy unavailable",
                "code",
                "RITUAL_POLICY_UNAVAILABLE",
                "policy",
                "ritual-launch-authority-v1"));
  }

  @ExceptionHandler(com.seasonplan.work.api.WorkPolicyUnavailableException.class)
  ResponseEntity<Map<String, Object>> workPolicyUnavailable(
      com.seasonplan.work.api.WorkPolicyUnavailableException error) {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .body(
            Map.of(
                "message",
                "Work policy unavailable",
                "code",
                "WORK_POLICY_UNAVAILABLE",
                "policy",
                error.policy()));
  }

  @ExceptionHandler(com.seasonplan.reference.api.ReferenceUnavailableException.class)
  ResponseEntity<Map<String, Object>> referenceUnavailable(
      com.seasonplan.reference.api.ReferenceUnavailableException error) {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .body(
            Map.of(
                "message",
                "Reference evidence unavailable",
                "code",
                "REFERENCE_UNAVAILABLE",
                "capability",
                error.capability()));
  }

  @ExceptionHandler(DataIntegrityViolationException.class)
  ResponseEntity<Map<String, Object>> disabledAccount(DataIntegrityViolationException error) {
    // The account guards raise CHECK violations with fixed primary messages.
    if (error.getMostSpecificCause() instanceof SQLException sql
        && "23514".equals(sql.getSQLState())
        && sql.getMessage() != null) {
      String primaryMessage = sql.getMessage().lines().findFirst().orElse("");
      if (primaryMessage.endsWith(": linked account is disabled")) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
            .body(
                Map.of(
                    "code", "ASSIGNEE_ACCOUNT_DISABLED",
                    "message", "Нельзя назначить работу отключённой учётной записи."));
      }
      if (primaryMessage.endsWith(": season plan creator account is disabled")) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
            .body(
                Map.of(
                    "code", "PLAN_CREATOR_ACCOUNT_DISABLED",
                    "message", "Учётная запись создателя плана отключена."));
      }
    }
    throw error;
  }

  @ExceptionHandler(ParticipantProvisionConflictException.class)
  ResponseEntity<Map<String, Object>> participantProvisionConflict(
      ParticipantProvisionConflictException error) {
    return ResponseEntity.status(HttpStatus.CONFLICT)
        .body(Map.of("code", error.code().name(), "message", error.getMessage()));
  }

  @ExceptionHandler(DomainValidationException.class)
  ResponseEntity<Map<String, Object>> validation(DomainValidationException error) {
    return ResponseEntity.badRequest()
        .body(
            Map.of(
                "message", error.getMessage(),
                "errors", error.fieldErrors()));
  }

  @ExceptionHandler(com.seasonplan.pollen.api.PollenCommandPendingException.class)
  ResponseEntity<Map<String, Object>> pollenPending(
      com.seasonplan.pollen.api.PollenCommandPendingException error) {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .body(
            Map.of(
                "message",
                error.getMessage(),
                "code",
                "POLLEN_OPERATION_PENDING",
                "operationId",
                error.operationId().toString()));
  }

  @ExceptionHandler(PollenTreeUnavailableException.class)
  ResponseEntity<Map<String, Object>> pollenTreeUnavailable(PollenTreeUnavailableException error) {
    return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
        .body(Map.of("message", "Pollen Tree is unavailable"));
  }

  @ExceptionHandler(NotFoundException.class)
  ResponseEntity<Map<String, Object>> notFound(NotFoundException error) {
    return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", error.getMessage()));
  }
}
