package com.pushwoosh.internal.network;

import androidx.annotation.NonNull;

import org.json.JSONObject;

/**
 * Second concrete wire protocol behind {@link RequestManager}.
 *
 * <p>The request manager applies its gates before calling {@link #send} and picks the methods that go
 * through the adapter, so an adapter never decides whether a request may leave the device, and it must not
 * fall back to HTTP on its own. It is called on the network executor for asynchronous sends and on the
 * caller's thread for synchronous ones, so it must not assume a particular thread.
 */
public interface ProtocolAdapter {
    /**
     * Sends one request and returns the backend's response body.
     *
     * @param method one of the {@link ProtocolRouting#isGrpcExperimentMethod experiment methods}
     * @param params the same unwrapped request params the HTTP path would put under {@code "request"}
     * @param authorization the same {@code Token <apiToken>} value the HTTP path sends
     * @throws NetworkException a failure the caller sees as is; a {@link ConnectionException} keeps its
     *     transient/terminal verdict for the existing retry owners. A failure before anything reached the network
     *     must be a {@link RequestNotSentException} (or a {@link RequestBlockedException} for a local refusal), so
     *     the operation record does not claim a send that did not happen
     */
    @NonNull ProtocolResponse send(@NonNull String method, @NonNull JSONObject params, @NonNull String authorization)
            throws NetworkException;
}
