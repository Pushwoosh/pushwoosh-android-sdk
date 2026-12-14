package com.pushwoosh.internal.network;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.pushwoosh.internal.utils.PWLog;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Process-wide protocol choice for the request manager: the requested {@link WireProtocol}, the installed
 * {@link ProtocolAdapter} and the {@link OperationRecorder}. Thread-safe; the protocol and the adapter are read
 * once per send.
 * <p>
 * Switching the protocol never replaces the request manager, so components holding a reference to it keep
 * working; a send already inside the manager keeps the protocol it entered with.
 */
public final class ProtocolRouting {
    private static final String TAG = "ProtocolRouting";

    public static final String REGISTER_DEVICE = "registerDevice";
    public static final String SET_TAGS = "setTags";

    private static final Set<String> GRPC_EXPERIMENT_METHODS =
            Collections.unmodifiableSet(new HashSet<>(Arrays.asList(REGISTER_DEVICE, SET_TAGS)));

    /**
     * The methods the gRPC experiment carries. The core owns the set and routes by it alone: an installed
     * adapter is sent exactly these, and a {@link WireProtocol#GRPC} choice with no adapter refuses only these
     * and keeps every other method on HTTP.
     */
    public static boolean isGrpcExperimentMethod(@Nullable String method) {
        return method != null && GRPC_EXPERIMENT_METHODS.contains(method);
    }

    @NonNull private volatile WireProtocol requestedProtocol = WireProtocol.HTTP;

    @Nullable private volatile ProtocolAdapter adapter;

    @Nullable private volatile OperationRecorder recorder;

    public void setRequestedProtocol(@NonNull WireProtocol protocol) {
        requestedProtocol = protocol;
    }

    @NonNull public WireProtocol requestedProtocol() {
        return requestedProtocol;
    }

    public void installAdapter(@Nullable ProtocolAdapter adapter) {
        this.adapter = adapter;
    }

    @Nullable public ProtocolAdapter adapter() {
        return adapter;
    }

    public void setRecorder(@Nullable OperationRecorder recorder) {
        this.recorder = recorder;
    }

    boolean hasRecorder() {
        return recorder != null;
    }

    void record(@NonNull OperationRecord record) {
        OperationRecorder current = recorder;
        if (current == null) {
            return;
        }
        try {
            current.onOperation(record);
        } catch (Exception e) {
            PWLog.error(TAG, "Operation recorder failed", e);
        }
    }
}
