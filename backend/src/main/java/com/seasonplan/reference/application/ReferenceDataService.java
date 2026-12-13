package com.seasonplan.reference.application;

import com.seasonplan.reference.api.*;
import com.seasonplan.reference.application.port.*;
import java.time.Clock;
import java.util.*;

public final class ReferenceDataService implements ReferenceData {
  private final CalendarEvidenceClient client;
  private final CalendarEvidenceRepository store;
  private final CalendarEvidencePolicy policy;
  private final Clock clock;

  public ReferenceDataService(
      CalendarEvidenceClient client,
      CalendarEvidenceRepository store,
      CalendarEvidencePolicy policy,
      Clock clock) {
    this.client = client;
    this.store = store;
    this.policy = policy;
    this.clock = clock;
  }

  public Receipt evaluate(CalendarRequest request) {
    String version = policy.version();
    CalendarEvidence result;
    try {
      result = client.evaluate(request);
    } catch (RuntimeException ex) {
      throw new ReferenceUnavailableException("calendar-provider");
    }
    var now = clock.instant();
    result.requireScope(request, now);
    policy.requireAcceptable(result, now);
    var receipt = new Receipt(UUID.randomUUID(), result, version, now);
    store.insert(receipt);
    return receipt;
  }

  public List<String> validate(CalendarRequest request) {
    return evaluate(request).evidence().findings();
  }

  public Optional<Receipt> evidence(UUID id) {
    return store.find(id);
  }

  public void requireCurrent(UUID id, CalendarRequest scope) {
    var receipt =
        store.find(id).orElseThrow(() -> new ReferenceUnavailableException("calendar-receipt"));
    var now = clock.instant();
    if (!receipt.policyVersion().equals(policy.version())
        || !receipt.evidence().findings().isEmpty())
      throw new ReferenceUnavailableException("calendar-receipt");
    receipt.evidence().requireScope(scope, now);
    policy.requireAcceptable(receipt.evidence(), now);
  }

  public List<TerritoryEvidence> territories(int limit, int offset) {
    if (limit < 1 || limit > 100 || offset < 0)
      throw new IllegalArgumentException("invalid reference page");
    return List.copyOf(store.territories(limit, offset));
  }

  public List<MetricDefinition> metrics() {
    return List.of(MetricDefinition.values());
  }
}
