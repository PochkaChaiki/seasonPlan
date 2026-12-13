package com.seasonplan.workflows.application;

import com.seasonplan.reporting.api.CatalogVersionProvider;
import com.seasonplan.reporting.api.RequiredTaskResults;
import com.seasonplan.reporting.domain.SeasonReport;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.work.api.WorkTaskQueries;
import java.util.*;

/**
 * Foreign facts pass through owner APIs. Missing required categories remain incomplete blockers.
 */
public final class ReportSourceAdapters implements RequiredTaskResults, CatalogVersionProvider {
  private final WorkTaskQueries work;
  private final com.seasonplan.work.api.WorkQueries assignments;
  private final SeasonQueries seasons;

  public ReportSourceAdapters(
      WorkTaskQueries work,
      com.seasonplan.work.api.WorkQueries assignments,
      SeasonQueries seasons) {
    this.work = work;
    this.assignments = assignments;
    this.seasons = seasons;
  }

  public List<SeasonReport.TaskResult> requiredResults(UUID plan) {
    return work.requiredWork(plan).stream()
        .map(
            f -> {
              if (f.taskId() == null)
                return new SeasonReport.TaskResult(
                    UUID.nameUUIDFromBytes(
                        (plan + ":" + f.category())
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                    f.category(),
                    f.complete());
              var participants =
                  assignments.assignmentsForTask(f.taskId()).stream()
                      .filter(
                          assignment ->
                              assignment.status()
                                      == com.seasonplan.work.domain.AssignmentStatus.CONFIRMED
                                  && assignment.confirmedAt() != null)
                      .sorted(Comparator.comparing(com.seasonplan.work.api.AssignmentFacts::id))
                      .map(
                          assignment ->
                              new SeasonReport.TaskParticipation(
                                  assignment.id(),
                                  assignment.fairyId(),
                                  assignment.role(),
                                  assignment.confirmedAt()))
                      .toList();
              return new SeasonReport.TaskResult(
                  f.taskId(), f.category(), f.complete(), participants);
            })
        .toList();
  }

  public String forPlan(UUID plan) {
    var rules = seasons.get(plan).executionRules();
    if (rules == null) throw new com.seasonplan.reporting.api.ReportPolicyUnavailableException();
    return rules.version();
  }
}
