package com.seasonplan.ritual.adapter.out.fake;

import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.ritual.api.RitualCommands.Started;
import com.seasonplan.ritual.application.port.RitualAuthority;
import com.seasonplan.ritual.domain.RitualLaunchRules;
import com.seasonplan.ritual.domain.RitualSession;
import com.seasonplan.season.api.SeasonFacts;

/** Local authorization only; the command still requires a separate current Chief sanction. */
public final class EducationalRitualAuthority implements RitualAuthority {
    private static final String VERSION = "educational-ritual-authority-v1";
    public void requireAvailable() { }
    public Sanction authorize(SeasonFacts plan, CurrentActor actor) {
        return new Sanction(plan.materialRevision(),
                VERSION + ":" + plan.id() + ":" + plan.materialRevision() + ":" + actor.userId(), VERSION);
    }
    public String requireSuccessfulCompletion(SeasonFacts plan, RitualSession session, Started launch, CurrentActor actor) {
        RitualLaunchRules.requireCurrent(plan, session, launch);
        return VERSION;
    }
}
