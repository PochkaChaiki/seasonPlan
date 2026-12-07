package com.seasonplan.season.application;

import com.seasonplan.audit.api.*;
import com.seasonplan.identity.api.AccessDeniedForRoleException;
import com.seasonplan.identity.api.CurrentActor;
import com.seasonplan.season.api.*;
import com.seasonplan.season.application.port.*;
import com.seasonplan.season.domain.OperationalSeasonRules;
import com.seasonplan.shared.domain.ExecutionTime;
import java.time.Clock;
import java.util.*;

public final class OperationalSeasonControlService implements OperationalSeasonControl {
    private final SeasonPlanRepository plans;
    private final OperationalSeasonReceipts receipts;
    private final CommandTransaction transactions;
    private final OperationalSeasonEvidence source;
    private final OperationalSeasonPolicy policy;
    private final AuditTrail audit;
    private final Clock clock;

    public OperationalSeasonControlService(SeasonPlanRepository plans, OperationalSeasonReceipts receipts,
            CommandTransaction transactions, OperationalSeasonEvidence source, OperationalSeasonPolicy policy, AuditTrail audit, Clock clock) {
        this.plans = plans; this.receipts = receipts; this.transactions = transactions;
        this.source = source; this.policy = policy; this.audit = audit; this.clock = clock;
    }

    @Override public Receipt execute(Command command, CurrentActor actor) {
        return transactions.execute(command.planId(), () -> {
            var plan = ServiceSupport.copy(ServiceSupport.plan(plans, command.planId()));
            var prior = receipts.find(command.operationId());
            if (prior.isPresent()) {
                var receipt = prior.get();
                if (!receipt.command().equals(command) || !receipt.actorId().equals(actor.userId()))
                    OperationalSeasonRules.reject("operationId", "operational decision replay conflicts");
                return receipt;
            }
            if (!command.editVersion().equals(plan.editVersion())) throw new StalePlanEditException();
            var before = plan.status();
            OperationalSeasonRules.requireState(command.kind(), before);
            var now = ExecutionTime.canonical(clock.instant());
            var evidence = source.inspect(command.planId(), command.kind());
            var stabilization = Optional.ofNullable(command.stabilizationId()).flatMap(id -> receipts.find(command.planId(), id));
            var decision = policy.decide(command, SeasonFactMapper.facts(plan), evidence, actor, now, stabilization);
            if (decision == null) throw new OperationalPolicyUnavailableException("season-operational-control-v1");
            if (!decision.allowed()) throw new AccessDeniedForRoleException("Operational decision not permitted");
            OperationalSeasonRules.requireEvidence(command, before, evidence, stabilization.orElse(null));
            var actorId = actor.userId().toString();
            switch (command.kind()) {
                case ENTER_CORRECTION -> plan.enterCorrection(actorId, now);
                case RESUME -> plan.resumeAfterCorrection(actorId, now);
                case RECOVER_TO_ACTIVE -> plan.recoverActive(actorId, now);
                case RECOVER_TO_CORRECTION -> plan.recoverCorrection(actorId, now);
                case CANCEL -> plan.cancel(actorId, now);
                case STABILIZE -> { /* Evidence only; no state or edit-token change. */ }
            }
            if (command.kind() != Kind.STABILIZE) plan = plans.save(plan);
            var accepted = new Receipt(command, actor.userId(), now, plan.materialRevision(), before, plan.status(), plan.editVersion(), evidence, decision);
            receipts.insert(accepted);
            audit.append(plan.id(), AuditAction.SEASON_OPERATIONAL_DECISION, actorId,
                    command.kind() + " operation=" + command.operationId() + " policy=" + decision.policyVersion());
            return accepted;
        });
    }
}
