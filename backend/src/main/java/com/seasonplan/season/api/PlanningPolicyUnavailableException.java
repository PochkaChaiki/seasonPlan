package com.seasonplan.season.api;

public final class PlanningPolicyUnavailableException extends RuntimeException {
    private final String policy;

    public PlanningPolicyUnavailableException(String policy) {
        super("Approved planning policy required: " + policy);
        this.policy = policy;
    }

    public String policy() { return policy; }
}
