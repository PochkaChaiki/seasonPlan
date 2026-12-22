package com.seasonplan.notification.adapter.in.web;

import com.seasonplan.identity.api.CurrentActorProvider;
import com.seasonplan.notification.api.NotificationInboxItem;
import com.seasonplan.notification.api.NotificationInboxQueries;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** HTTP endpoints for notification. */
@RestController
@PreAuthorize("isAuthenticated()")
public class NotificationController {
  private final CurrentActorProvider actors;
  private final NotificationInboxQueries inbox;

  /** Creates a notification controller from the supplied actors and inbox. */
  public NotificationController(CurrentActorProvider actors, NotificationInboxQueries inbox) {
    this.actors = actors;
    this.inbox = inbox;
  }

  /** Returns the notifications. */
  @GetMapping("/notifications")
  public List<NotificationInboxItem> notifications() {
    return inbox.findLatestByRecipient(actors.currentActor().userId());
  }
}
