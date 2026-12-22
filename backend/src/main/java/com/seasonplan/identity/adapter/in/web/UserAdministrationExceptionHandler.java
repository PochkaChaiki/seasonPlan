package com.seasonplan.identity.adapter.in.web;

import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.UserAdministrationException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Converts user administration exception into an application response. */
@RestControllerAdvice
public class UserAdministrationExceptionHandler {
  @ExceptionHandler(AccessDeniedForRoleException.class)
  ResponseEntity<Map<String, Object>> forbidden(AccessDeniedForRoleException error) {
    return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", error.getMessage()));
  }

  @ExceptionHandler(UserAdministrationException.class)
  ResponseEntity<Map<String, String>> handle(UserAdministrationException error) {
    HttpStatus status =
        switch (error.kind()) {
          case VALIDATION -> HttpStatus.BAD_REQUEST;
          case DUPLICATE_USERNAME -> HttpStatus.CONFLICT;
          case INVALID_CURRENT_PASSWORD -> HttpStatus.BAD_REQUEST;
          case ACCOUNT_NOT_FOUND -> HttpStatus.NOT_FOUND;
          case ACCOUNT_PROTECTED,
              ACCOUNT_HAS_UNRESOLVED_ASSIGNMENTS,
              ACCOUNT_HAS_UNRESOLVED_CORRECTIONS,
              ACCOUNT_HAS_UNRESOLVED_PLANS ->
              HttpStatus.CONFLICT;
        };
    String code =
        switch (error.kind()) {
          case VALIDATION -> "VALIDATION_FAILED";
          case DUPLICATE_USERNAME -> "USERNAME_CONFLICT";
          default -> error.kind().name();
        };
    return ResponseEntity.status(status).body(Map.of("code", code, "message", error.getMessage()));
  }
}
