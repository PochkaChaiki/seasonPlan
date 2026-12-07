package com.seasonplan.pollen.application.port;

import com.seasonplan.shared.domain.DomainValidationException;
import java.util.List;
import java.util.Map;

/** Authoritative provider denial BEFORE mutation, never used for transport or malformed responses. */
public final class PollenProviderRejectedException extends DomainValidationException {
    private final boolean capacityDeficit;

    public PollenProviderRejectedException(Map<String, List<String>> errors) {
        this(errors, false);
    }

    private PollenProviderRejectedException(Map<String, List<String>> errors, boolean capacityDeficit) {
        super(errors);
        this.capacityDeficit = capacityDeficit;
    }

    public static PollenProviderRejectedException insufficientCapacity(String field) {
        return new PollenProviderRejectedException(Map.of(field, List.of("insufficient Pollen Tree capacity")), true);
    }

    public boolean capacityDeficit() { return capacityDeficit; }
}
