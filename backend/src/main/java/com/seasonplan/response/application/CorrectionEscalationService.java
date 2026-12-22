package com.seasonplan.response.application;

import com.seasonplan.audit.api.AuditAction;
import com.seasonplan.audit.api.AuditTrail;
import com.seasonplan.notification.api.NotificationOutbox;
import com.seasonplan.response.application.port.CorrectionActionRepository;
import com.seasonplan.response.application.port.CorrectionEscalationJobs;
import com.seasonplan.response.application.port.CorrectionEscalationPolicy;
import com.seasonplan.season.api.CommandTransaction;
import com.seasonplan.season.api.SeasonQueries;
import java.time.Clock;
import java.util.Set;

/** Coordinates correction escalation operations. */
public final class CorrectionEscalationService {
  private final CorrectionEscalationJobs jobs;
  private final CorrectionActionRepository subjects;
  private final SeasonQueries seasons;
  private final CommandTransaction tx;
  private final NotificationOutbox outbox;
  private final AuditTrail audit;
  private final CorrectionEscalationPolicy policy;
  private final Clock clock;

  /** Creates a correction escalation service with its required collaborators. */
  public CorrectionEscalationService(
      CorrectionEscalationJobs jobs,
      CorrectionActionRepository subjects,
      SeasonQueries seasons,
      CommandTransaction tx,
      NotificationOutbox outbox,
      AuditTrail audit,
      CorrectionEscalationPolicy policy,
      Clock clock) {
    this.jobs = jobs;
    this.subjects = subjects;
    this.seasons = seasons;
    this.tx = tx;
    this.outbox = outbox;
    this.audit = audit;
    this.policy = policy;
    this.clock = clock;
  }

  /** Schedules eligible correction escalation jobs that are not already tracked. */
  public void seed() {
    jobs.seed(clock.instant());
  }

  /** Processes one eligible correction escalation item, if available. */
  public boolean runOne() {
    var candidate = jobs.claim(clock.instant());
    if (candidate.isEmpty()) {
      return false;
    }
    var claim = candidate.get();
    try {
      tx.execute(
          claim.planId(),
          () -> {
            jobs.requireClaim(claim, clock.instant());
            var subject = subjects.find(claim.subjectId()).orElseThrow();
            var season = seasons.get(claim.planId());
            boolean terminal =
                com.seasonplan.response.domain.CorrectionEscalationRules.terminal(
                    subject.status(), season.status());
            if (terminal) {
              jobs.complete(
                  claim,
                  clock.instant(),
                  true,
                  "terminal-no-notification observed=" + subject,
                  clock.instant());
              return null;
            }
            String version = policy.version();
            if (version == null || version.isBlank()) {
              throw new IllegalStateException("policy version required");
            }
            var decision = policy.evaluate(subject, season, clock.instant());
            com.seasonplan.response.domain.CorrectionEscalationRules.requireNextRun(
                decision.finished(), decision.nextRun(), clock.instant());
            String key =
                "CorrectionEscalation:"
                    + claim.subjectId()
                    + ":"
                    + version
                    + ":"
                    + decision.noticeKey();
            if (!decision.recipients().isEmpty()) {
              outbox.enqueue(
                  new NotificationOutbox.Event(
                      key,
                      claim.planId(),
                      "CORRECTION_ESCALATION_EVALUATED",
                      decision.recipients(),
                      Set.of(NotificationOutbox.Channel.IN_APP, NotificationOutbox.Channel.EMAIL),
                      decision.message(),
                      clock.instant()));
            }
            String receipt =
                "subject="
                    + claim.subjectId()
                    + " policy="
                    + version
                    + " actor="
                    + decision.actorId()
                    + " notice="
                    + key
                    + " next="
                    + decision.nextRun()
                    + " finished="
                    + decision.finished()
                    + " observed="
                    + subject;
            audit.appendForObject(
                claim.planId(),
                claim.subjectId().toString(),
                AuditAction.CORRECTION_ESCALATION_EVALUATED,
                decision.actorId(),
                receipt);
            jobs.complete(claim, decision.nextRun(), decision.finished(), receipt, clock.instant());
            return null;
          });
    } catch (RuntimeException ex) {
      jobs.fail(claim, clock.instant());
    }
    return true;
  }
}
