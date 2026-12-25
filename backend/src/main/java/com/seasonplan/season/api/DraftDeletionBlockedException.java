package com.seasonplan.season.api;

/** The draft could not be deleted safely. */
public final class DraftDeletionBlockedException extends RuntimeException {
  /** Reasons a draft cannot be deleted. */
  public enum Reason {
    NOT_DRAFT("Only draft plans can be deleted."),
    POLLEN_PENDING("Reconcile the unresolved pollen operation before deleting this draft."),
    POLLEN_ACTIVE("Resolve the active pollen reservation before deleting this draft."),
    DEPENDENCIES_ACTIVE("Complete or close the draft's active work before deleting it."),
    EVIDENCE_UNAVAILABLE(
        "Pollen reservation evidence could not be verified. No draft was deleted.");

    private final String message;

    Reason(String message) {
      this.message = message;
    }
  }

  private final Reason reason;

  /** Creates a deletion failure for a specific reason. */
  public DraftDeletionBlockedException(Reason reason) {
    super(reason.message);
    this.reason = reason;
  }

  /** Returns the deletion blocker. */
  public Reason reason() {
    return reason;
  }
}
