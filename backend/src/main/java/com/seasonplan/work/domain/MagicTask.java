package com.seasonplan.work.domain;

import com.seasonplan.shared.domain.TimeWindow;
import java.util.UUID;

/** Task that a participant prepares and performs for a season plan. */
public class MagicTask {
  private UUID id;
  private UUID seasonPlanId;
  private String title;
  private String description;
  private String requiredTalent;
  private TimeWindow timeWindow;
  private MagicTaskStatus status;
  private String category;

  /** Initializes the magic task. */
  public MagicTask() {}

  /** Initializes the magic task and validates its inputs. */
  public MagicTask(
      String title,
      String description,
      String requiredTalent,
      TimeWindow timeWindow,
      MagicTaskStatus status) {
    this(title, description, requiredTalent, timeWindow, status, null);
  }

  /** Initializes the magic task and validates its inputs. */
  public MagicTask(
      String title,
      String description,
      String requiredTalent,
      TimeWindow timeWindow,
      MagicTaskStatus status,
      String category) {
    this.title = title;
    this.description = description;
    this.requiredTalent = requiredTalent;
    this.timeWindow = timeWindow;
    this.status = status;
    this.category = category;
  }

  /** Returns the unique identifier of the magic task. */
  public UUID id() {
    return id;
  }

  public void setId(UUID id) {
    this.id = id;
  }

  /** Returns the season plan ID. */
  public UUID seasonPlanId() {
    return seasonPlanId;
  }

  public void setSeasonPlanId(UUID seasonPlanId) {
    this.seasonPlanId = seasonPlanId;
  }

  /** Returns the title. */
  public String title() {
    return title;
  }

  /** Returns the description. */
  public String description() {
    return description;
  }

  /** Returns the required talent. */
  public String requiredTalent() {
    return requiredTalent;
  }

  /** Returns the time window. */
  public TimeWindow timeWindow() {
    return timeWindow;
  }

  /** Returns the status. */
  public MagicTaskStatus status() {
    return status;
  }

  /** Returns the category. */
  public String category() {
    return category;
  }

  /** Updates the from. */
  public void updateFrom(MagicTask draft) {
    if (this.status == MagicTaskStatus.COMPLETED || this.status == MagicTaskStatus.CANCELLED) {
      throw new IllegalStateException("terminal task is immutable");
    }
    this.category = draft.category;
    this.title = draft.title;
    this.description = draft.description;
    this.requiredTalent = draft.requiredTalent;
    this.timeWindow = draft.timeWindow;
    this.status = draft.status;
  }
}
