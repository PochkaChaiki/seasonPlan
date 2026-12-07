package com.seasonplan.pollen.application.port;

import com.seasonplan.pollen.api.PollenResources.Calculation;
import java.util.Optional;
import java.util.UUID;

public interface PollenDemandReceipts {
    Optional<Calculation> find(UUID id);
    void insert(Calculation value);
}
