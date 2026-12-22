package com.seasonplan.work.application;

import com.seasonplan.notification.api.NotificationOutbox;
import com.seasonplan.work.application.port.ParticipantAccountLink;
import com.seasonplan.work.domain.AssignmentStatus;
import com.seasonplan.work.domain.FairyAssignment;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Model for assignment confirmation notices. */
public final class AssignmentConfirmationNotices {
  private final ParticipantAccountLink accounts;
  private final NotificationOutbox outbox;

  /** Creates assignment confirmation notices from the supplied accounts and outbox. */
  public AssignmentConfirmationNotices(ParticipantAccountLink accounts, NotificationOutbox outbox) {
    this.accounts = accounts;
    this.outbox = outbox;
  }

  void proposed(UUID planId, FairyAssignment assignment, String coordinatorId, Instant now) {
    if (assignment.status() != AssignmentStatus.PROPOSED) {
      return;
    }
    // A participant label is not an account ID. If no link exists, the assigning coordinator must
    // follow up.
    var account = accounts.accountForParticipant(assignment.fairyId());
    outbox.enqueue(
        new NotificationOutbox.Event(
            "assignment-confirmation:" + assignment.id(),
            planId,
            "ASSIGNMENT_CONFIRMATION_REQUESTED",
            Set.of(account.map(UUID::toString).orElse(coordinatorId)),
            Set.of(NotificationOutbox.Channel.IN_APP, NotificationOutbox.Channel.EMAIL),
            account.isPresent()
                ? "A task assignment was proposed for your confirmation"
                : "A task assignment was proposed without a linked participant account",
            now));
  }
}
