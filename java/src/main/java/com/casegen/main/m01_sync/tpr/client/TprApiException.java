package com.casegen.main.m01_sync.tpr.client;

public class TprApiException extends RuntimeException {
    public enum Kind {
        NOT_CONFIGURED, NOT_FOUND, TIMEOUT, UPSTREAM_ERROR
    }

    private final Kind kind;

    public TprApiException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
