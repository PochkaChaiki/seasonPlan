package com.seasonplan.season.api;

public final class OperationalPolicyUnavailableException extends RuntimeException {
    private final String policy;
    public OperationalPolicyUnavailableException(String policy) {
        super("Approved operational policy or evidence required: " + policy);
        this.policy = policy;
    }
    public String policy() { return policy; }
}
