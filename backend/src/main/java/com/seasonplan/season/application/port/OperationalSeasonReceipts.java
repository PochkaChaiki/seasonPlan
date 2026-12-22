package com.seasonplan.season.application.port;

import com.seasonplan.season.api.OperationalSeasonControl.Receipt;
import java.util.Optional;
import java.util.UUID;

/** Capability boundary for operational season receipts. */
public interface OperationalSeasonReceipts {
  /** Finds the receipt by operation ID. */
  Optional<Receipt> find(UUID operationId);

  /** Finds the receipt by plan ID. */
  default Optional<Receipt> find(UUID planId, UUID operationId) {
    return find(operationId).filter(receipt -> receipt.command().planId().equals(planId));
  }

  /** Inserts the receipt. */
  void insert(Receipt receipt);
}
