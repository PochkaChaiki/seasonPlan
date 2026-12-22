package com.seasonplan.season.domain;

/** A named readiness requirement and whether it has been completed. */
public class ChecklistItem {
  private String key;
  private boolean complete;

  /** Initializes the checklist item. */
  public ChecklistItem() {}

  /** Creates a checklist item from the supplied key and complete. */
  public ChecklistItem(String key, boolean complete) {
    this.key = key;
    this.complete = complete;
  }

  /** Returns the key. */
  public String key() {
    return key;
  }

  /** Completes the checklist item. */
  public boolean complete() {
    return complete;
  }

  /** Marks the checklist item as complete. */
  public void markComplete() {
    this.complete = true;
  }
}
