package com.pushwoosh.internal.network;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Scripted stand-in for a second wire protocol: no socket, no gRPC.
 *
 * <p>Answers with scripted {@link ProtocolResponse}s or throws scripted
 * exceptions, and records every call. {@link #blockNextSend()} parks the next send inside the adapter
 * until {@link #release()}, so a test can act while a call is in flight. An unscripted send raises
 * {@code AssertionError}, which the manager does not narrow into a network failure.
 */
class FakeProtocolAdapter implements ProtocolAdapter {
    private static final long BLOCK_MS = 5000;

    static final class Call {
        final String method;
        final JSONObject params;
        final String authorization;

        Call(String method, JSONObject params, String authorization) {
            this.method = method;
            this.params = params;
            this.authorization = authorization;
        }
    }

    private final Deque<Object> scripted = new ArrayDeque<>();
    private final List<Call> calls = Collections.synchronizedList(new ArrayList<>());

    @Nullable private volatile CountDownLatch entered;

    @Nullable private volatile CountDownLatch release;

    synchronized FakeProtocolAdapter respondWith(@NonNull JSONObject body, @Nullable String baseUrl) {
        scripted.addLast(new ProtocolResponse(body, baseUrl));
        return this;
    }

    synchronized FakeProtocolAdapter failWith(@NonNull RuntimeException failure) {
        scripted.addLast(failure);
        return this;
    }

    synchronized FakeProtocolAdapter failWith(@NonNull NetworkException failure) {
        scripted.addLast(failure);
        return this;
    }

    synchronized FakeProtocolAdapter failWith(@NonNull LinkageError failure) {
        scripted.addLast(failure);
        return this;
    }

    void blockNextSend() {
        entered = new CountDownLatch(1);
        release = new CountDownLatch(1);
    }

    boolean awaitEntered() throws InterruptedException {
        CountDownLatch latch = entered;
        return latch != null && latch.await(BLOCK_MS, TimeUnit.MILLISECONDS);
    }

    void release() {
        CountDownLatch latch = release;
        if (latch != null) {
            latch.countDown();
        }
    }

    @NonNull @Override
    public ProtocolResponse send(@NonNull String method, @NonNull JSONObject params, @NonNull String authorization)
            throws NetworkException {
        calls.add(new Call(method, params, authorization));
        CountDownLatch enteredLatch = entered;
        CountDownLatch releaseLatch = release;
        if (enteredLatch != null && releaseLatch != null && enteredLatch.getCount() > 0) {
            enteredLatch.countDown();
            try {
                releaseLatch.await(BLOCK_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        Object outcome;
        synchronized (this) {
            outcome = scripted.pollFirst();
        }
        if (outcome == null) {
            throw new AssertionError("FakeProtocolAdapter: nothing scripted for " + method);
        }
        if (outcome instanceof NetworkException) {
            throw (NetworkException) outcome;
        }
        if (outcome instanceof RuntimeException) {
            throw (RuntimeException) outcome;
        }
        if (outcome instanceof LinkageError) {
            throw (LinkageError) outcome;
        }
        return (ProtocolResponse) outcome;
    }

    int count() {
        return calls.size();
    }

    Call last() {
        synchronized (calls) {
            if (calls.isEmpty()) {
                throw new AssertionError("FakeProtocolAdapter: no send was made");
            }
            return calls.get(calls.size() - 1);
        }
    }
}
