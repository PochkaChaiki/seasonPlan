package com.seasonplan.season.application.port;

import com.seasonplan.season.api.OperationalSeasonControl.Receipt;
import java.util.Optional;
import java.util.UUID;

public interface OperationalSeasonReceipts {
    Optional<Receipt> find(UUID operationId);
    default Optional<Receipt> find(UUID planId, UUID operationId) {
        return find(operationId).filter(receipt -> receipt.command().planId().equals(planId));
    }
    void insert(Receipt receipt);
}
