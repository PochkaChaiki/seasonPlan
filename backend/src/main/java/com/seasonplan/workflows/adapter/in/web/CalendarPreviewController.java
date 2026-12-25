package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.reference.api.CalendarRequest;
import com.seasonplan.reference.api.NaturalCalendarValidation;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Checks the editor's calendar scope without accepting a plan or issuing evidence. */
@RestController
public class CalendarPreviewController {
  private final NaturalCalendarValidation calendar;
  private final CurrentActorProvider actors;

  /** Creates the calendar preview endpoint. */
  public CalendarPreviewController(
      NaturalCalendarValidation calendar, CurrentActorProvider actors) {
    this.calendar = calendar;
    this.actors = actors;
  }

  /** Returns the result of a non-authoritative calendar check. */
  @PostMapping("/reference/calendar-preview")
  @PreAuthorize("hasRole('FAIRY_PLANNER')")
  public NaturalCalendarValidation.Preview preview(@RequestBody CalendarRequest request) {
    actors.currentActor();
    return calendar.preview(request);
  }
}
