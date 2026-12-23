package com.seasonplan.monitoring.performance;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/** TC-21-4 window oracle for scheduled cycle evidence. */
final class RefreshWindow {
  private static final Duration MIN = Duration.ofMinutes(1);
  private static final Duration MAX = Duration.ofMinutes(5);

  private RefreshWindow() {}

  record Result(String verdict, Instant deadline, List<Duration> intervals, Duration tail) {}

  record Cycle(Instant attempt, Instant fetched, Instant end, Instant commit, boolean failed) {}

  static boolean publicationOnTime(Instant slot, Instant published, Instant cutoff) {
    return !published.isAfter(cutoff)
        && !published.isBefore(slot)
        && published.isBefore(slot.plusSeconds(2));
  }

  static Result reconcile(Instant firstLimit, Instant through, Collection<Cycle> cycles) {
    var commits = cycles.stream().map(Cycle::commit).filter(Objects::nonNull).sorted().toList();
    var deadline = deadline(firstLimit, through, commits);
    var stop = through.isBefore(deadline) ? through : deadline;
    var inWindow = cycles.stream().filter(cycle -> !cycle.attempt().isAfter(stop)).toList();
    boolean failed =
        inWindow.stream().anyMatch(cycle -> cycle.failed() && reached(cycle.end(), stop));
    var unknown =
        inWindow.stream()
            .filter(cycle -> !(cycle.failed() && reached(cycle.end(), stop)))
            .filter(
                cycle ->
                    !reached(cycle.fetched(), stop)
                        || !reached(cycle.end(), stop)
                        || !reached(cycle.commit(), stop))
            .map(Cycle::attempt)
            .toList();
    return assessEvidence(firstLimit, through, commits, unknown, failed);
  }

  private static boolean reached(Instant evidence, Instant stop) {
    return evidence != null && !evidence.isAfter(stop);
  }

  static Instant lastCommit(List<Instant> commits) {
    return commits.stream().max(Instant::compareTo).orElseThrow();
  }

  static Result assess(Instant firstLimit, Instant through, List<Instant> commits) {
    return assessEvidence(firstLimit, through, commits, List.of(), false);
  }

  private static Instant deadline(Instant firstLimit, Instant through, List<Instant> commits) {
    var fallback = firstLimit.plus(MAX.multipliedBy(4));
    return commits.size() >= 4
            && reached(commits.get(3), through)
            && reached(commits.get(3), fallback)
        ? commits.get(3).plus(MAX)
        : fallback;
  }

  private static Result assessEvidence(
      Instant firstLimit,
      Instant through,
      List<Instant> commits,
      List<Instant> unknown,
      boolean failed) {
    var deadline = deadline(firstLimit, through, commits);
    var stop = through.isBefore(deadline) ? through : deadline;
    var intervals = new ArrayList<Duration>();
    Instant previous = null;
    for (var commit : commits) {
      if (commit.isAfter(stop)) {
        break;
      }
      if (previous == null) {
        failed |= commit.isAfter(firstLimit) && evidenceComplete(unknown, firstLimit);
      } else {
        var interval = Duration.between(previous, commit);
        intervals.add(interval);
        failed |=
            interval.compareTo(MIN) < 0
                || interval.compareTo(MAX) > 0 && evidenceComplete(unknown, previous.plus(MAX));
      }
      previous = commit;
    }
    var tail = previous == null ? Duration.ZERO : Duration.between(previous, stop);
    var missingBy = previous == null ? firstLimit : previous.plus(MAX);
    failed |= !stop.isBefore(missingBy) && evidenceComplete(unknown, missingBy);
    String verdict =
        failed ? "FAIL" : stop.isBefore(deadline) || !unknown.isEmpty() ? "BLOCKED" : "PASS";
    return new Result(verdict, deadline, List.copyOf(intervals), tail);
  }

  private static boolean evidenceComplete(List<Instant> unknown, Instant by) {
    return unknown.stream().noneMatch(attempt -> reached(attempt, by));
  }
}
