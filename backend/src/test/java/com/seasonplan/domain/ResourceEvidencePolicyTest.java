package com.seasonplan.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.seasonplan.season.api.ResourceEvidenceSource.Reservation;
import com.seasonplan.season.api.ResourceEvidenceSource.Status;
import com.seasonplan.season.domain.SeasonPlanPolicy;
import com.seasonplan.shared.domain.DomainValidationException;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class ResourceEvidencePolicyTest {
  private final UUID plan = UUID.randomUUID();

  @Test
  void approvalRequiresLatestConfirmation() {
    var confirmed =
        new Reservation(UUID.randomUUID(), plan, Status.CONFIRMED, "accepted", 1L, false);
    var rejected = new Reservation(UUID.randomUUID(), plan, Status.REJECTED, "denied", 1L, false);
    var unrelated =
        new Reservation(UUID.randomUUID(), plan, Status.CONFIRMED, "accepted", 1L, false);
    assertThat(SeasonPlanPolicy.requireReservation(plan, Optional.of(confirmed)))
        .isSameAs(confirmed);
    assertThatCode(
            () ->
                SeasonPlanPolicy.requireFundingForApproval(
                    plan, 1, confirmed, Optional.of(confirmed)))
        .doesNotThrowAnyException();
    assertThatThrownBy(
            () ->
                SeasonPlanPolicy.requireFundingForApproval(
                    plan, 1, rejected, Optional.of(confirmed)))
        .isInstanceOf(DomainValidationException.class);
    assertThatThrownBy(
            () ->
                SeasonPlanPolicy.requireFundingForApproval(
                    plan, 1, confirmed, Optional.of(unrelated)))
        .isInstanceOf(DomainValidationException.class);
  }

  @ParameterizedTest(name = "TC-02-2: {0} reserve at revision {1} for plan revision 2")
  @CsvSource({"PENDING,2", "CONFIRMED,1"})
  void approvalReportsTheFundingFieldForPendingOrStaleEvidence(Status status, long revision) {
    var latest = new Reservation(UUID.randomUUID(), plan, status, null, revision, false);
    var confirmation =
        status == Status.CONFIRMED ? Optional.of(latest) : Optional.<Reservation>empty();
    assertThatThrownBy(
            () -> SeasonPlanPolicy.requireFundingForApproval(plan, 2, latest, confirmation))
        .isInstanceOfSatisfying(
            DomainValidationException.class,
            error -> assertThat(error.fieldErrors()).containsOnlyKeys("pollenReservation"));
  }

  @Test
  void pendingReplacementBlocksApprovalEvenWithAnOlderConfirmation() {
    var pending = new Reservation(UUID.randomUUID(), plan, Status.PENDING, null, 1L, false);
    var confirmed =
        new Reservation(UUID.randomUUID(), plan, Status.CONFIRMED, "accepted", 1L, false);
    assertThatThrownBy(
            () ->
                SeasonPlanPolicy.requireFundingForApproval(
                    plan, 1, pending, Optional.of(confirmed)))
        .isInstanceOf(DomainValidationException.class);
  }

  @ParameterizedTest
  @EnumSource(Status.class)
  void missingAuthoritativeConfirmationCannotApproveOrReturnBasedOnLookup(Status status) {
    var latest =
        new Reservation(UUID.randomUUID(), plan, status, "capacity unavailable", 1L, false);
    assertThatThrownBy(
            () -> SeasonPlanPolicy.requireFundingForApproval(plan, 1, latest, Optional.empty()))
        .isInstanceOf(DomainValidationException.class);
  }

  @Test
  void missingForeignUnconfirmedUnboundAndUnknownEvidenceCannotAuthorizeApproval() {
    var latest = new Reservation(UUID.randomUUID(), plan, Status.PENDING, null, 1L, false);
    assertThatThrownBy(() -> SeasonPlanPolicy.requireReservation(plan, Optional.empty()))
        .isInstanceOf(DomainValidationException.class);
    assertThatThrownBy(
            () ->
                SeasonPlanPolicy.requireReservation(
                    plan,
                    Optional.of(
                        new Reservation(
                            UUID.randomUUID(),
                            UUID.randomUUID(),
                            Status.CONFIRMED,
                            null,
                            1L,
                            false))))
        .isInstanceOf(DomainValidationException.class);
    for (Reservation invalid :
        new Reservation[] {
          new Reservation(UUID.randomUUID(), UUID.randomUUID(), Status.CONFIRMED, null, 1L, false),
          new Reservation(UUID.randomUUID(), plan, Status.PENDING, null, 1L, false),
          new Reservation(UUID.randomUUID(), plan, null, null, 1L, false),
          new Reservation(UUID.randomUUID(), plan, Status.CONFIRMED, null, null, false),
          new Reservation(UUID.randomUUID(), plan, Status.CONFIRMED, null, 0L, false),
          new Reservation(UUID.randomUUID(), plan, Status.CONFIRMED, null, 1L, true)
        }) {
      assertThatThrownBy(
              () ->
                  SeasonPlanPolicy.requireFundingForApproval(plan, 1, latest, Optional.of(invalid)))
          .isInstanceOf(DomainValidationException.class);
    }
    var unresolved = new Reservation(latest.id(), plan, Status.PENDING, null, 1L, true);
    assertThatThrownBy(
            () ->
                SeasonPlanPolicy.requireFundingForApproval(
                    plan,
                    1,
                    unresolved,
                    Optional.of(
                        new Reservation(
                            UUID.randomUUID(), plan, Status.CONFIRMED, null, 1L, false))))
        .isInstanceOf(DomainValidationException.class);
  }

  @Test
  void rejectedEvidenceWithoutReasonCannotReturnPlanForRevision() {
    assertThatThrownBy(
            () ->
                SeasonPlanPolicy.requireFundingForApproval(
                    plan,
                    1,
                    new Reservation(UUID.randomUUID(), plan, Status.REJECTED, " ", 1L, false),
                    Optional.empty()))
        .isInstanceOf(DomainValidationException.class);
  }

  @Test
  void newExplicitBindingAtLegacyBaselineZeroIsValidButUnknownLegacyFundingIsNot() {
    var current = new Reservation(UUID.randomUUID(), plan, Status.CONFIRMED, "ok", 0L, false);
    assertThatCode(
            () ->
                SeasonPlanPolicy.requireFundingForApproval(plan, 0, current, Optional.of(current)))
        .doesNotThrowAnyException();
    var unknown = new Reservation(current.id(), plan, Status.CONFIRMED, "ok", null, false);
    assertThatThrownBy(
            () ->
                SeasonPlanPolicy.requireFundingForApproval(plan, 0, unknown, Optional.of(unknown)))
        .isInstanceOf(DomainValidationException.class);
  }
}
