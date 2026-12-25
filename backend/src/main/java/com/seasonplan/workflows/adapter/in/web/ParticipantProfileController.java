package com.seasonplan.workflows.adapter.in.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.shared.domain.DomainValidationException;
import com.seasonplan.shared.domain.TimeWindow;
import com.seasonplan.work.api.ParticipantProfiles;
import com.seasonplan.work.api.ParticipantProfiles.DirectoryEntry;
import com.seasonplan.work.api.ParticipantProfiles.Snapshot;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Scoped profile reads and edits. The account link and provisioning evidence are not DTO fields.
 */
@RestController
@PreAuthorize("isAuthenticated()")
public class ParticipantProfileController {
  private static final String PROFILE = "/work-participants/{id}/profile";
  private static final String SELF = "/me/work-participant";
  private final ParticipantProfiles profiles;
  private final CurrentActorProvider actors;

  /** Creates the HTTP adapter with the trusted actor provider. */
  public ParticipantProfileController(ParticipantProfiles profiles, CurrentActorProvider actors) {
    this.profiles = profiles;
    this.actors = actors;
  }

  /** Operational facts only, with a deterministic order for talents. */
  public record ProfileBody(
      String id, String displayName, List<String> talents, List<TimeWindow> availability) {}

  /** Lists linked profiles for the coordinator editor, not for assignment selection. */
  @GetMapping("/work-participants/profiles/page")
  public ResponseEntity<List<DirectoryEntry>> listEditable(
      @RequestParam(defaultValue = "50") int limit, @RequestParam(defaultValue = "0") int offset) {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(profiles.listEditable(limit, offset, actors.currentActor()));
  }

  /** Gets linked participant facts for a coordinator. */
  @GetMapping(PROFILE)
  public ResponseEntity<ProfileBody> get(@PathVariable String id) {
    return response(profiles.get(id, actors.currentActor()));
  }

  /** Replaces only the editable participant fields. */
  @PutMapping(path = PROFILE, consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<ProfileBody> update(
      @PathVariable String id, @RequestHeader HttpHeaders headers, @RequestBody JsonNode body) {
    var token = ParticipantProfileEditToken.parse(headers.getOrEmpty(HttpHeaders.IF_MATCH));
    requireFields(body, "displayName", "talents", "availability");
    return response(
        profiles.update(
            id,
            token,
            text(body.get("displayName"), "displayName"),
            talents(body.get("talents")),
            windows(body.get("availability")),
            actors.currentActor()));
  }

  /** Gets the facts linked to the active account. */
  @GetMapping(SELF)
  public ResponseEntity<ProfileBody> getOwn() {
    return response(profiles.getOwn(actors.currentActor()));
  }

  /** Replaces only the active participant's own talents. */
  @PutMapping(path = SELF + "/talents", consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<ProfileBody> updateOwnTalents(
      @RequestHeader HttpHeaders headers, @RequestBody JsonNode body) {
    var token = ParticipantProfileEditToken.parse(headers.getOrEmpty(HttpHeaders.IF_MATCH));
    requireFields(body, "talents");
    return response(
        profiles.updateOwnTalents(token, talents(body.get("talents")), actors.currentActor()));
  }

  private static ResponseEntity<ProfileBody> response(Snapshot snapshot) {
    var facts = snapshot.facts();
    var body =
        new ProfileBody(
            facts.id(),
            facts.displayName(),
            facts.talents().stream().sorted().toList(),
            facts.availability());
    return ResponseEntity.ok()
        .eTag(snapshot.version().toString())
        .cacheControl(CacheControl.noStore())
        .body(body);
  }

  private static void requireFields(JsonNode node, String... fields) {
    if (!node.isObject() || node.size() != fields.length) {
      throw invalid("body", "send exactly the editable fields for this operation");
    }
    for (String field : fields) {
      if (!node.has(field)) {
        throw invalid(field, "field is required");
      }
    }
  }

  private static Set<String> talents(JsonNode values) {
    if (!values.isArray()) {
      throw invalid("talents", "send an array of talent names");
    }
    var talents = new HashSet<String>();
    for (JsonNode value : values) {
      talents.add(text(value, "talents"));
    }
    return talents;
  }

  private static List<TimeWindow> windows(JsonNode values) {
    if (!values.isArray()) {
      throw invalid("availability", "send an array of availability windows");
    }
    var windows = new ArrayList<TimeWindow>();
    for (JsonNode value : values) {
      requireFields(value, "start", "end");
      try {
        windows.add(
            new TimeWindow(
                LocalDateTime.parse(text(value.get("start"), "start")),
                LocalDateTime.parse(text(value.get("end"), "end"))));
      } catch (DateTimeParseException invalidTime) {
        throw invalid("availability", "use local ISO date-times without an offset");
      }
    }
    return windows;
  }

  private static String text(JsonNode value, String field) {
    if (!value.isTextual()) {
      throw invalid(field, "value must be a string");
    }
    return value.textValue();
  }

  private static DomainValidationException invalid(String field, String message) {
    return new DomainValidationException(Map.of(field, List.of(message)));
  }
}
