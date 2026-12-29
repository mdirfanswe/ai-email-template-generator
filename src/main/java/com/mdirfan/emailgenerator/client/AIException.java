package com.mdirfan.emailgenerator.client;

public final class AIException extends RuntimeException {

    private final Reason reason;

    AIException(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }

    public enum Reason {
        NOT_CONFIGURED, UPSTREAM_FAILURE, TIMEOUT, INVALID_RESPONSE
    }
}
