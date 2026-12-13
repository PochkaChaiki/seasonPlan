package com.seasonplan.reference.application.port;

import com.seasonplan.reference.api.ReferenceData.Receipt;
import java.util.*;

public interface CalendarEvidenceRepository {
  java.util.List<com.seasonplan.reference.api.ReferenceData.TerritoryEvidence> territories(
      int limit, int offset);

  void insert(Receipt receipt);

  Optional<Receipt> find(UUID id);
}
