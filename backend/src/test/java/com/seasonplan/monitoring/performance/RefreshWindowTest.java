package com.seasonplan.monitoring.performance;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class RefreshWindowTest {
  private static final Instant START = Instant.parse("2030-03-01T10:00:00Z");
  private static final Instant FIRST_LIMIT = START.plusSeconds(120);

  private RefreshWindow.Result assess(long through, long... commits) {
    var times = Arrays.stream(commits).mapToObj(START::plusSeconds).toList();
    return RefreshWindow.assess(FIRST_LIMIT, START.plusSeconds(through), times);
  }

  @Test
  void boundariesAreInclusiveAndLaterCommitsNeverExtendTheFourthDeadline() {
    var result = assess(1200, 120, 180, 480, 540, 600, 840, 841);
    assertThat(result.deadline()).isEqualTo(START.plusSeconds(840));
    assertThat(result.intervals())
        .containsExactly(
            Duration.ofSeconds(60),
            Duration.ofSeconds(300),
            Duration.ofSeconds(60),
            Duration.ofSeconds(60),
            Duration.ofSeconds(240));
    assertThat(result.verdict()).isEqualTo("PASS");
  }

  @Test
  void fiveMinutesWithoutAnotherCommitFailButPartialTailDoesNot() {
    assertThat(assess(479, 60, 120, 180).verdict()).isEqualTo("BLOCKED");
    assertThat(assess(480, 60, 120, 180).verdict()).isEqualTo("FAIL");
    assertThat(assess(540, 60, 120, 180, 240).verdict()).isEqualTo("FAIL");
    var result = assess(540, 60, 120, 180, 240, 460);
    assertThat(result.tail()).isEqualTo(Duration.ofSeconds(80));
    assertThat(result.verdict()).isEqualTo("PASS");
  }

  @Test
  void doNotHideMissedOrFastCyclesEvenWhenEvidenceStopsEarly() {
    assertThat(assess(119).verdict()).isEqualTo("BLOCKED");
    assertThat(assess(120).verdict()).isEqualTo("FAIL");
    assertThat(assess(120).deadline()).isEqualTo(FIRST_LIMIT.plusSeconds(1200));
    assertThat(assess(400, 121, 190).verdict()).isEqualTo("FAIL");
    assertThat(assess(540, 60, 120, 180, 240, 299, 440).verdict()).isEqualTo("FAIL");
    assertThat(assess(400, 60, 361).verdict()).isEqualTo("FAIL");
  }

  @Test
  void onePageIsOneUpdateAtTheLastCommitAcrossAllItsKeys() {
    var times = List.of(START.plusMillis(123), START, START.plusMillis(123));
    assertThat(RefreshWindow.lastCommit(times)).isEqualTo(START.plusMillis(123));
    var commits = List.of(START, START.plusSeconds(60).minusNanos(1000));
    assertThat(RefreshWindow.assess(FIRST_LIMIT, FIRST_LIMIT, commits).verdict()).isEqualTo("FAIL");
  }

  @Test
  void earlyWakeCannotUseTheFourthCommitBeforeItIsObserved() {
    var result = assess(239, 60, 120, 180, 240);
    assertThat(result.deadline()).isEqualTo(FIRST_LIMIT.plusSeconds(1200));
    assertThat(result.verdict()).isEqualTo("BLOCKED");
  }

  @Test
  void missingOrUnverifiableOutcomeCannotPass() {
    assertThat(withCycle(540, 500, 501L, null, null, false).verdict()).isEqualTo("BLOCKED");
    assertThat(withCycle(540, 500, null, 510L, null, false).verdict()).isEqualTo("BLOCKED");
    assertThat(withCycle(540, 500, 501L, 510L, null, false).verdict()).isEqualTo("BLOCKED");
    assertThat(withCycle(540, 500, 501L, 541L, 541L, false).verdict()).isEqualTo("BLOCKED");
  }

  @Test
  void confirmedMismatchedOrFailedCycleFailsOnlyInsideTheWindow() {
    assertThat(withCycle(600, 500, 501L, 540L, null, true).verdict()).isEqualTo("FAIL");
    assertThat(withCycle(600, 500, null, 510L, null, true).verdict()).isEqualTo("FAIL");
    assertThat(withCycle(600, 541, 541L, 542L, null, true).verdict()).isEqualTo("PASS");
  }

  @Test
  void actualPublicationMustBeInItsOwnSlotAndInsideTheCutoff() {
    var slot = START.plusSeconds(30);
    assertThat(RefreshWindow.publicationOnTime(slot, slot.plusMillis(1999), slot.plusSeconds(2)))
        .isTrue();
    assertThat(RefreshWindow.publicationOnTime(slot, slot.minusNanos(1000), slot.plusSeconds(2)))
        .isFalse();
    assertThat(RefreshWindow.publicationOnTime(slot, slot.plusSeconds(2), slot.plusSeconds(2)))
        .isFalse();
    assertThat(RefreshWindow.publicationOnTime(slot, slot, slot)).isTrue();
    assertThat(RefreshWindow.publicationOnTime(slot, slot.plusMillis(1), slot)).isFalse();
  }

  private RefreshWindow.Result withCycle(
      long through, long attempt, Long fetch, Long end, Long commit, boolean failed) {
    var complete =
        Arrays.stream(new long[] {60, 120, 180, 240, 460})
            .mapToObj(
                t ->
                    new RefreshWindow.Cycle(
                        START.plusSeconds(t - 1),
                        START.plusSeconds(t - 1),
                        START.plusSeconds(t),
                        START.plusSeconds(t),
                        false))
            .collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new));
    complete.add(
        new RefreshWindow.Cycle(
            START.plusSeconds(attempt), instant(fetch), instant(end), instant(commit), failed));
    return RefreshWindow.reconcile(FIRST_LIMIT, START.plusSeconds(through), complete);
  }

  private Instant instant(Long seconds) {
    return seconds == null ? null : START.plusSeconds(seconds);
  }
}
