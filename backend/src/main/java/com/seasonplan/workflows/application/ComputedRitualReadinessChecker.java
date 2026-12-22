package com.seasonplan.workflows.application;

import com.seasonplan.pollen.api.PollenOperations;
import com.seasonplan.pollen.api.ReservationFacts;
import com.seasonplan.response.api.ResponseQueries;
import com.seasonplan.response.domain.MagicIncident;
import com.seasonplan.ritual.api.ReadinessEvaluation;
import com.seasonplan.ritual.api.RitualReadinessChecker;
import com.seasonplan.season.api.SeasonCalendarStatus;
import com.seasonplan.season.api.SeasonQueries;
import com.seasonplan.season.api.SeasonReadiness;
import com.seasonplan.shared.application.LegacyExecutionMetadataException;
import com.seasonplan.work.api.WorkQueries;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Collect current facts, then ask the ritual domain for a readiness decision. */
public final class ComputedRitualReadinessChecker
    implements RitualReadinessChecker, SeasonReadiness {
  private final SeasonQueries seasons;
  private final WorkQueries work;
  private final PollenOperations pollen;
  private final ResponseQueries response;
  private final ReadinessEvaluation evaluation;
  private final SeasonCalendarStatus calendar;
  private final java.util.function.Function<
          UUID, List<com.seasonplan.season.api.SeasonApprovalEvidence.ConditionReceipt>>
      conditions;

  private record Current(Readiness ritual, Assessment season) {}

  /** Initializes the computed ritual readiness checker and validates its inputs. */
  public ComputedRitualReadinessChecker(
      SeasonQueries seasons,
      WorkQueries work,
      PollenOperations pollen,
      ResponseQueries response,
      ReadinessEvaluation evaluation) {
    this(
        seasons,
        work,
        pollen,
        response,
        evaluation,
        id -> new SeasonCalendarStatus.Assessment(null, List.of()));
  }

  /** Initializes the computed ritual readiness checker and validates its inputs. */
  public ComputedRitualReadinessChecker(
      SeasonQueries seasons,
      WorkQueries work,
      PollenOperations pollen,
      ResponseQueries response,
      ReadinessEvaluation evaluation,
      SeasonCalendarStatus calendar) {
    this(seasons, work, pollen, response, evaluation, calendar, id -> List.of());
  }

  /** Initializes the computed ritual readiness checker and validates its inputs. */
  public ComputedRitualReadinessChecker(
      SeasonQueries seasons,
      WorkQueries work,
      PollenOperations pollen,
      ResponseQueries response,
      ReadinessEvaluation evaluation,
      SeasonCalendarStatus calendar,
      java.util.function.Function<
              UUID, List<com.seasonplan.season.api.SeasonApprovalEvidence.ConditionReceipt>>
          conditions) {
    this.conditions = conditions;
    this.seasons = seasons;
    this.work = work;
    this.pollen = pollen;
    this.response = response;
    this.evaluation = evaluation;
    this.calendar = calendar;
  }

  @Override
  public List<String> blockers(UUID id) {
    return inspect(id).blockers();
  }

  @Override
  public Assessment assess(UUID id) {
    return current(id).season();
  }

  @Override
  public Readiness inspect(UUID id) {
    return current(id).ritual();
  }

  private Current current(UUID id) {
    var plan = seasons.get(id);
    evaluation.requireCatalog(plan);
    var latest = pollen.findLatestBySeasonPlanId(id);
    var authoritative =
        evaluation.requiresResourceAuthority(id, latest)
            ? pollen.findAuthoritativeConfirmedBySeasonPlanId(id)
            : Optional.<com.seasonplan.pollen.api.ReservationFacts>empty();
    var facts =
        work.tasksForPlan(id).stream()
            .map(
                task -> new ReadinessEvaluation.TaskFacts(task, work.assignmentsForTask(task.id())))
            .toList();
    List<MagicIncident> currentIncidents;
    try {
      currentIncidents = response.incidentsForPlan(id);
    } catch (RuntimeException ex) {
      for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
        if (cause instanceof LegacyExecutionMetadataException) {
          evaluation.legacyRecordsUnavailable();
        }
      }
      throw ex;
    }
    var satisfied = conditions.apply(id);
    var keys =
        satisfied.stream()
            .map(com.seasonplan.season.api.SeasonApprovalEvidence.ConditionReceipt::conditionKey)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
    var outcome = evaluation.evaluate(plan, latest, authoritative, facts, currentIncidents, keys);
    var calendarStatus = calendar.inspect(id);
    var blockers = new ArrayList<>(outcome.blockers());
    blockers.addAll(calendarStatus.blockers());
    var tasks =
        facts.stream()
            .map(
                fact ->
                    new Task(
                        fact.task().id(),
                        fact.task().status().name(),
                        fact.task().category(),
                        fact.task().requiredTalent(),
                        fact.assignments().stream()
                            .map(
                                value ->
                                    new Confirmation(
                                        value.id(),
                                        value.fairyId(),
                                        value.role(),
                                        value.talent(),
                                        value.status().name(),
                                        value.confirmedAt()))
                            .toList()))
            .toList();
    var rules = plan.executionRules();
    return new Current(
        new Readiness(blockers, outcome.participants(), outcome.requiredEvents()),
        new Assessment(
            blockers,
            calendarStatus.receiptId(),
            rules.version(),
            rules.seasonalCatalogVersion(),
            latest.map(ComputedRitualReadinessChecker::funding).orElse(null),
            authoritative.map(ComputedRitualReadinessChecker::funding).orElse(null),
            tasks,
            currentIncidents.stream()
                .filter(MagicIncident::critical)
                .map(MagicIncident::id)
                .toList(),
            outcome.requiredEvents(),
            satisfied));
  }

  private static Funding funding(ReservationFacts facts) {
    return new Funding(
        facts.id(),
        facts.materialRevision(),
        facts.confirmedAmount(),
        facts.status().name(),
        facts.unresolvedOperation());
  }
}
