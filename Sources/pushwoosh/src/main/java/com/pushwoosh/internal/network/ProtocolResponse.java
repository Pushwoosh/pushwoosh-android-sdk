package com.pushwoosh.internal.network;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONObject;

/**
 * Successful result of a {@link ProtocolAdapter} send: the body the request parses, shaped like the
 * {@code "response"} object of the HTTP envelope, and the server's base URL hint, if any.
 */
public final class ProtocolResponse {
    @NonNull private final JSONObject body;

    @Nullable private final String baseUrl;

    public ProtocolResponse(@NonNull JSONObject body, @Nullable String baseUrl) {
        this.body = body;
        this.baseUrl = baseUrl;
    }

    @NonNull public JSONObject body() {
        return body;
    }

    @Nullable public String baseUrl() {
        return baseUrl;
    }
}
