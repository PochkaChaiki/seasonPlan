package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.work.api.ParticipantProfileConflictException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Maps version, assignment, and malformed JSON errors for profile edits. */
@RestControllerAdvice(assignableTypes = ParticipantProfileController.class)
public class ParticipantProfileExceptionHandler {
  @ExceptionHandler(ParticipantProfileEditToken.class)
  ResponseEntity<Map<String, String>> invalidToken(ParticipantProfileEditToken error) {
    return error(error.status, error.code, error.getMessage());
  }

  @ExceptionHandler(ParticipantProfileConflictException.class)
  ResponseEntity<Map<String, String>> conflict(ParticipantProfileConflictException error) {
    return switch (error.kind()) {
      case STALE ->
          error(HttpStatus.PRECONDITION_FAILED, "PARTICIPANT_EDIT_TOKEN_STALE", error.getMessage());
      case ASSIGNMENT ->
          error(HttpStatus.CONFLICT, "PARTICIPANT_ASSIGNMENT_CONFLICT", error.getMessage());
    };
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  ResponseEntity<Map<String, String>> invalidBody() {
    return error(HttpStatus.BAD_REQUEST, "PARTICIPANT_INVALID_JSON", "Send a valid JSON body.");
  }

  private static ResponseEntity<Map<String, String>> error(
      HttpStatus status, String code, String message) {
    return ResponseEntity.status(status).body(Map.of("code", code, "message", message));
  }
}
