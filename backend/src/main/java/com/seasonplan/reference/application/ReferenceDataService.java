package com.seasonplan.reference.application;

import com.seasonplan.reference.api.CalendarEvidence;
import com.seasonplan.reference.api.CalendarRequest;
import com.seasonplan.reference.api.MetricDefinition;
import com.seasonplan.reference.api.ReferenceData;
import com.seasonplan.reference.api.ReferenceUnavailableException;
import com.seasonplan.reference.application.port.CalendarEvidenceClient;
import com.seasonplan.reference.application.port.CalendarEvidencePolicy;
import com.seasonplan.reference.application.port.CalendarEvidenceRepository;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Coordinates reference data operations. */
public final class ReferenceDataService implements ReferenceData {
  private final CalendarEvidenceClient client;
  private final CalendarEvidenceRepository store;
  private final CalendarEvidencePolicy policy;
  private final Clock clock;

  /** Creates a reference data service with its required collaborators. */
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

  /** Evaluates the supplied facts for reference data. */
  public Receipt evaluate(CalendarRequest request) {
    final String version = policy.version();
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

  /** Validates the reference data. */
  public List<String> validate(CalendarRequest request) {
    return evaluate(request).evidence().findings();
  }

  /** Returns the evidence for reference data. */
  public Optional<Receipt> evidence(UUID id) {
    return store.find(id);
  }

  /** Checks the current before allowing the operation. */
  public void requireCurrent(UUID id, CalendarRequest scope) {
    var receipt =
        store.find(id).orElseThrow(() -> new ReferenceUnavailableException("calendar-receipt"));
    var now = clock.instant();
    if (!receipt.policyVersion().equals(policy.version())
        || !receipt.evidence().findings().isEmpty()) {
      throw new ReferenceUnavailableException("calendar-receipt");
    }
    receipt.evidence().requireScope(scope, now);
    policy.requireAcceptable(receipt.evidence(), now);
  }

  /** Returns the territories. */
  public List<TerritoryEvidence> territories(int limit, int offset) {
    if (limit < 1 || limit > 100 || offset < 0) {
      throw new IllegalArgumentException("invalid reference page");
    }
    return List.copyOf(store.territories(limit, offset));
  }

  /** Returns the metrics. */
  public List<MetricDefinition> metrics() {
    return List.of(MetricDefinition.values());
  }
}
