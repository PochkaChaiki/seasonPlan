package com.seasonplan.pollen.api;

public final class PollenPolicyUnavailableException extends RuntimeException {
    private final String policy;
    public PollenPolicyUnavailableException(String policy) {
        super("Approved pollen rule or provider capability required: " + policy);
        this.policy = policy;
    }
    public String policy() { return policy; }
}
