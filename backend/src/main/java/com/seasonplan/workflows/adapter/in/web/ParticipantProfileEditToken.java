package com.seasonplan.workflows.adapter.in.web;

import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

final class ParticipantProfileEditToken extends RuntimeException {
  private static final Pattern ETAG =
      Pattern.compile("\"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\"");
  final HttpStatus status;
  final String code;

  private ParticipantProfileEditToken(HttpStatus status, String code, String message) {
    super(message);
    this.status = status;
    this.code = code;
  }

  static UUID parse(List<String> values) {
    if (values.isEmpty()) {
      throw new ParticipantProfileEditToken(
          HttpStatus.PRECONDITION_REQUIRED,
          "PARTICIPANT_EDIT_TOKEN_REQUIRED",
          "Send the profile ETag in If-Match.");
    }
    if (values.size() == 1) {
      String value = values.get(0).trim();
      if (ETAG.matcher(value).matches()) {
        return UUID.fromString(value.substring(1, value.length() - 1));
      }
    }
    throw new ParticipantProfileEditToken(
        HttpStatus.BAD_REQUEST,
        "PARTICIPANT_EDIT_TOKEN_INVALID",
        "If-Match must contain one participant profile ETag.");
  }
}
