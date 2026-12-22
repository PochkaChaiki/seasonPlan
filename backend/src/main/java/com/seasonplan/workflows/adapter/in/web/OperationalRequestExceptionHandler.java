package com.seasonplan.workflows.adapter.in.web;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Keep owner validation details and provider internals out of transport errors. */
@RestControllerAdvice(
    assignableTypes = {
      RitualController.class,
      MetricController.class,
      ResponseController.class,
      PollenExecutionController.class,
      ReportingController.class
    })
public class OperationalRequestExceptionHandler {
  /** Returns the invalid. */
  @ExceptionHandler(IllegalArgumentException.class)
  public ResponseEntity<Map<String, String>> invalid(IllegalArgumentException error) {
    return ResponseEntity.badRequest()
        .body(
            Map.of(
                "code", "INVALID_OPERATIONAL_REQUEST", "message", "Invalid operational request"));
  }
}
