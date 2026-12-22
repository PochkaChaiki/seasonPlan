package com.seasonplan.workflows.adapter.in.web;

import com.seasonplan.season.api.SeasonFacts.ChecklistFact;

record ChecklistItemResponse(String key, boolean complete) {
  static ChecklistItemResponse from(ChecklistFact item) {
    return new ChecklistItemResponse(item.key(), item.complete());
  }
}
