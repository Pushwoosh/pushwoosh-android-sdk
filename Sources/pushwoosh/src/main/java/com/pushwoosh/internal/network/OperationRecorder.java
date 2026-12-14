package com.pushwoosh.internal.network;

import androidx.annotation.NonNull;

/**
 * Receives one {@link OperationRecord} per send handled by the request manager. Called on the thread
 * that ran the send; must not block.
 */
public interface OperationRecorder {
    void onOperation(@NonNull OperationRecord record);
}
