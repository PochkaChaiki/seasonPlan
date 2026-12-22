package com.seasonplan.pollen.application.port;

import com.seasonplan.pollen.api.PollenResources.Calculation;
import java.util.Optional;
import java.util.UUID;

/** Capability boundary for pollen demand receipts. */
public interface PollenDemandReceipts {
  /** Finds the calculation by ID. */
  Optional<Calculation> find(UUID id);

  /** Inserts the pollen demand receipts. */
  void insert(Calculation value);
}
