package com.pushwoosh.internal.network;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Diagnostic record of one send: which protocol was requested, which one actually reached the network
 * and how the send ended. Timing is diagnostic only and proves nothing about connections or backend
 * completion.
 */
public final class OperationRecord {
    public enum Outcome {
        SUCCESS,
        FAILED,
        BLOCKED
    }

    @NonNull private final String method;

    @NonNull private final WireProtocol requested;

    @Nullable private final WireProtocol actual;

    @NonNull private final Outcome outcome;

    @Nullable private final String detail;

    private final long startedAtMillis;
    private final long elapsedMillis;

    /**
     * @param actual the protocol that touched the network, {@code null} when the send was blocked or failed before
     *     it; a failure the transport did not classify as not sent keeps the protocol, since it may have reached it
     * @param detail the failure message, {@code null} on success
     */
    public OperationRecord(
            @NonNull String method,
            @NonNull WireProtocol requested,
            @Nullable WireProtocol actual,
            @NonNull Outcome outcome,
            @Nullable String detail,
            long startedAtMillis,
            long elapsedMillis) {
        this.method = method;
        this.requested = requested;
        this.actual = actual;
        this.outcome = outcome;
        this.detail = detail;
        this.startedAtMillis = startedAtMillis;
        this.elapsedMillis = elapsedMillis;
    }

    @NonNull public String method() {
        return method;
    }

    @NonNull public WireProtocol requested() {
        return requested;
    }

    @Nullable public WireProtocol actual() {
        return actual;
    }

    @NonNull public Outcome outcome() {
        return outcome;
    }

    @Nullable public String detail() {
        return detail;
    }

    public long startedAtMillis() {
        return startedAtMillis;
    }

    public long elapsedMillis() {
        return elapsedMillis;
    }

    @NonNull @Override
    public String toString() {
        return "OperationRecord{" + method + ", requested=" + requested + ", actual=" + actual + ", outcome=" + outcome
                + ", detail=" + detail + ", elapsedMillis=" + elapsedMillis + "}";
    }
}
