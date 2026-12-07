package com.seasonplan.work.application;

import com.seasonplan.shared.application.NotFoundException;
import com.seasonplan.work.api.ParticipantQueries;
import com.seasonplan.work.domain.MagicTask;
import com.seasonplan.work.domain.ParticipantRules;

final class ProvisionedParticipantEligibility {
    private ProvisionedParticipantEligibility() { }

    static void require(ParticipantQueries directory, String id, MagicTask task) {
        try {
            ParticipantRules.requireAvailable(directory.get(id), task);
        } catch (NotFoundException legacyParticipant) {
            // Existing assignments need not have a directory entry. Never ignore an existing entry.
        }
    }
}
