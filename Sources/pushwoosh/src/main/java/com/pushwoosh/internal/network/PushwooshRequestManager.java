//
// RequestManager.java
//
// Pushwoosh Push Notifications SDK
// www.pushwoosh.com
//
// MIT Licensed
package com.pushwoosh.internal.network;

import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.pushwoosh.function.Callback;
import com.pushwoosh.function.Result;
import com.pushwoosh.internal.utils.BackgroundExecutor;
import com.pushwoosh.internal.utils.PWLog;
import com.pushwoosh.repository.RegistrationPrefs;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Executes Pushwoosh backend requests over HTTP or, experimentally, over an installed {@link ProtocolAdapter}.
 * <p>
 * Wraps a {@link PushRequest} into a JSON envelope, dispatches it via {@link HttpTransport},
 * parses the response and returns a {@link Result} of typed data or {@link NetworkException}.
 * Gates outgoing traffic on: reverse proxy availability, base URL presence,
 * "remove all device data" state, and the {@link ServerCommunicationManager} switch.
 * Async calls run on the network executor; callbacks are delivered on the main thread.
 * <p>
 * Each send snapshots {@link ProtocolRouting#requestedProtocol()} when it enters the manager and keeps it to the
 * end. In {@link WireProtocol#GRPC} mode the {@link ProtocolRouting#isGrpcExperimentMethod experiment methods} go
 * through the adapter, after the same gates; everything else stays on HTTP, also when no adapter is installed.
 * There is no fallback from the adapter to HTTP.
 * While a recorder is set, every send ends with exactly one {@link OperationRecord}; without one no record is built.
 */
class PushwooshRequestManager implements RequestManager {
    private static final String TAG = "RequestManager";
    private static final String DEVICE_REMOVED_MSG =
            "Device data was removed from Pushwoosh and all interactions were stopped";
    private static final String COMMUNICATION_STOPPED_MSG =
            "Server communication stopped. Call Pushwoosh.startServerCommunication() to resume";
    private static final String LEGACY_PATH = "json/1.3/";
    private static final String GRPC_PROXY_UNSUPPORTED_MSG = "gRPC transport does not support reverse proxy";
    private static final String GRPC_NOT_INSTALLED_MSG = "gRPC transport is not installed";

    private final RegistrationPrefs registrationPrefs;
    private final ServerCommunicationManager serverCommunicationManager;

    @Nullable private volatile String baseRequestUrl;

    @Nullable private volatile ReverseProxy reverseProxy;

    private final boolean reverseProxyRequired;

    private final HttpTransport httpTransport;

    private final ProtocolRouting routing;

    PushwooshRequestManager(
            RegistrationPrefs registrationPrefs,
            ServerCommunicationManager serverCommunicationManager,
            boolean reverseProxyRequired,
            @NonNull HttpTransport httpTransport) {
        this(registrationPrefs, serverCommunicationManager, reverseProxyRequired, httpTransport, new ProtocolRouting());
    }

    PushwooshRequestManager(
            RegistrationPrefs registrationPrefs,
            ServerCommunicationManager serverCommunicationManager,
            boolean reverseProxyRequired,
            @NonNull HttpTransport httpTransport,
            @NonNull ProtocolRouting routing) {
        this.registrationPrefs = registrationPrefs;
        this.serverCommunicationManager = serverCommunicationManager;
        this.reverseProxyRequired = reverseProxyRequired;
        this.httpTransport = httpTransport;
        this.routing = routing;
    }

    /**
     * Delivers a request outcome on the main thread inside the SDK's error barrier.
     * <p>
     * Shared with {@code FakeRequestManager} in tests on purpose: a hand-written copy of this hop
     * cannot notice a regression in it.
     */
    static <R> void deliverOnMain(
            @Nullable Callback<R, NetworkException> callback, @NonNull Result<R, NetworkException> result) {
        if (callback == null) {
            return;
        }
        BackgroundExecutor.main(() -> {
            try {
                callback.process(result);
            } catch (Exception e) {
                PWLog.error(TAG, "Error processing callback", e);
            }
        });
    }

    @Override
    public <Response> void sendRequest(final PushRequest<Response> request) {
        sendRequest(request, null);
    }

    public <Response> void sendRequest(
            PushRequest<Response> request, @Nullable Callback<Response, NetworkException> callback) {
        sendRequest(request, null, callback);
    }

    /**
     * Sends the request asynchronously on the network executor.
     * <p>
     * The callback (when provided) is delivered on the main thread. The requested protocol is read here, on the
     * calling thread, so a switch made while the request waits for the network executor does not affect it.
     *
     * @param baseUrl optional override of the root; if {@code null}, the currently registered base URL is used.
     *     A request that declares an {@link PushRequest#getApiPath() API path} is resolved against this root
     *     rather than sent to it as is
     */
    @Override
    public <Response> void sendRequest(
            final PushRequest<Response> request,
            final String baseUrl,
            final Callback<Response, NetworkException> callback) {
        final WireProtocol protocol = routing.requestedProtocol();
        BackgroundExecutor.network(() -> {
            Result<Response, NetworkException> result = sendRequestSync(request, baseUrl, protocol);
            deliverOnMain(callback, result);
        });
    }

    /**
     * Synchronous variant of {@link #sendRequest}; must be called from a background thread.
     */
    @NonNull public <Response> Result<Response, NetworkException> sendRequestSync(PushRequest<Response> request) {
        return sendRequestSync(request, baseRequestUrl, routing.requestedProtocol());
    }

    /**
     * Persists and applies a new backend base URL.
     * <p>
     * The value is normalized by {@link RegistrationPrefs#updateBaseUrl} before being stored;
     * blank or invalid values are rejected.
     *
     * @return {@code true} if the URL was accepted and stored
     */
    @Override
    public boolean updateBaseUrl(final String baseUrl) {
        String normalized = registrationPrefs.updateBaseUrl(baseUrl);
        if (normalized != null) {
            baseRequestUrl = normalized;
            return true;
        }
        return false;
    }

    /**
     * Configures a reverse proxy URL and the custom headers attached to each request.
     * <p>
     * When set, all outgoing requests are routed through this URL, overriding any
     * caller-supplied base URL. The URL is normalized by {@link RegistrationPrefs#normalizeBaseUrl};
     * a rejected URL leaves both the proxy and the headers untouched. Pass {@code null} url to route
     * requests back to the base URL — the custom headers are dropped along with it, as they only
     * apply to the proxy endpoint; pass {@code null} headers to clear them. The URL and the headers
     * are published as one value, so a concurrent request never sees a mix of the two configurations.
     *
     * @return {@code true} if the settings were applied, {@code false} if the URL was rejected
     */
    @Override
    public boolean setReverseProxyUrl(String url, Map<String, String> headers) {
        if (url == null) {
            reverseProxy = null;
            return true;
        }
        String normalized = RegistrationPrefs.normalizeBaseUrl(url);
        if (normalized == null) {
            PWLog.error(TAG, "Reverse proxy URL rejected: " + url);
            return false;
        }
        reverseProxy = new ReverseProxy(normalized, headers);
        return true;
    }

    @NonNull private static <Response> Result<Response, NetworkException> blockedByMissingProxy(PushRequest<Response> request) {
        return blocked(request, "Reverse proxy is required but not configured");
    }

    @NonNull private static <Response> Result<Response, NetworkException> blockedByProxyWithoutLegacyPath(
            PushRequest<Response> request) {
        return blocked(request, "Reverse proxy URL does not end with " + LEGACY_PATH);
    }

    @NonNull private static <Response> Result<Response, NetworkException> blocked(PushRequest<Response> request, String reason) {
        PWLog.error(TAG, reason + ". Request blocked: " + request.getMethod());
        return Result.fromException(new RequestBlockedException(reason));
    }

    /**
     * Device-level gates shared by every protocol: "remove all device data" and paused server communication.
     *
     * @return the exception to fail the send with, or {@code null} when the request may go out
     */
    @Nullable private RequestBlockedException blockedByDeviceGates(PushRequest<?> request) {
        if (registrationPrefs.removeAllDeviceData().get()) {
            PWLog.warn(TAG, DEVICE_REMOVED_MSG + ". Request blocked: " + request.getMethod());
            return new RequestBlockedException(DEVICE_REMOVED_MSG);
        }
        if (serverCommunicationManager != null && !serverCommunicationManager.isServerCommunicationAllowed()) {
            PWLog.warn(TAG, COMMUNICATION_STOPPED_MSG + ". Request blocked: " + request.getMethod());
            return new RequestBlockedException(COMMUNICATION_STOPPED_MSG);
        }
        return null;
    }

    /**
     * Sends one request by the protocol snapshot and records its outcome, also when the send throws.
     */
    @NonNull private <Response> Result<Response, NetworkException> sendRequestSync(
            PushRequest<Response> request, String baseUrl, @NonNull WireProtocol requested) {
        long startedAtMillis = System.currentTimeMillis();
        long startNanos = System.nanoTime();
        Send<Response> sent = null;
        try {
            sent = route(request, baseUrl != null ? baseUrl : baseRequestUrl, requested);
            return sent.result;
        } finally {
            if (routing.hasRecorder()) {
                long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
                record(request, requested, sent, startedAtMillis, elapsedMillis);
            }
        }
    }

    /**
     * In {@link WireProtocol#GRPC} mode the {@link ProtocolRouting#isGrpcExperimentMethod experiment set} goes
     * through the installed adapter and is refused when no adapter is installed; every other method goes over
     * HTTP.
     */
    @NonNull private <Response> Send<Response> route(
            PushRequest<Response> request, String baseUrl, @NonNull WireProtocol requested) {
        if (requested == WireProtocol.GRPC && ProtocolRouting.isGrpcExperimentMethod(request.getMethod())) {
            return sendOverAdapter(request, baseUrl, routing.adapter());
        }
        return sendOverHttp(request, baseUrl);
    }

    /**
     * @param sent {@code null} when the send ended with an unchecked exception; recorded as a failure
     */
    private void record(
            PushRequest<?> request,
            WireProtocol requested,
            @Nullable Send<?> sent,
            long startedAtMillis,
            long elapsedMillis) {
        NetworkException failure = sent != null ? sent.result.getException() : null;
        OperationRecord.Outcome outcome;
        String detail;
        if (sent == null) {
            outcome = OperationRecord.Outcome.FAILED;
            detail = "send ended with an unexpected exception";
        } else if (failure == null) {
            outcome = OperationRecord.Outcome.SUCCESS;
            detail = null;
        } else if (failure instanceof RequestBlockedException) {
            outcome = OperationRecord.Outcome.BLOCKED;
            detail = failure.getMessage();
        } else {
            outcome = OperationRecord.Outcome.FAILED;
            detail = failure.getMessage();
        }
        routing.record(new OperationRecord(
                String.valueOf(request.getMethod()),
                requested,
                sent != null ? sent.touched : null,
                outcome,
                detail,
                startedAtMillis,
                elapsedMillis));
    }

    /**
     * The reverse proxy gates of the gRPC path: a required but missing proxy, or a configured one, which the
     * adapter does not support and must not bypass.
     *
     * @return the refusal, or {@code null} when the proxy configuration lets the send go on
     */
    @Nullable private <Response> Result<Response, NetworkException> blockedByGrpcProxyGates(PushRequest<Response> request) {
        ReverseProxy proxy = reverseProxy;
        if (reverseProxyRequired && proxy == null) {
            return blockedByMissingProxy(request);
        }
        if (proxy != null) {
            return blocked(request, GRPC_PROXY_UNSUPPORTED_MSG);
        }
        return null;
    }

    /**
     * Sends through the installed adapter after the gates the HTTP path applies; with no adapter installed the
     * send is refused once the proxy gates have had their say.
     * <p>
     * A {@link NetworkException} from the adapter is returned as is; any other failure, including a
     * {@link LinkageError} of a lazily loaded transport class, becomes a plain, terminal {@link NetworkException},
     * never a {@link ConnectionException}, so no retry owner repeats it. The send counts as having reached the
     * network once the adapter is called, unless the adapter reports otherwise with a
     * {@link RequestNotSentException} or {@link RequestBlockedException}: a failure it did not classify may have
     * happened on the wire.
     */
    @NonNull private <Response> Send<Response> sendOverAdapter(
            PushRequest<Response> request, @Nullable String callerBaseUrl, @Nullable ProtocolAdapter adapter) {
        Result<Response, NetworkException> refused = blockedByGrpcProxyGates(request);
        if (refused != null) {
            return new Send<>(refused, null);
        }
        if (adapter == null) {
            return new Send<>(blocked(request, GRPC_NOT_INSTALLED_MSG), null);
        }
        RequestBlockedException gate = blockedByDeviceGates(request);
        if (gate != null) {
            return new Send<>(Result.fromException(gate), null);
        }
        boolean rotatable = Objects.equals(callerBaseUrl, baseRequestUrl);
        JSONObject params;
        try {
            params = request.getParams();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Send<>(paramsFailed(request, e), null);
        } catch (Exception e) {
            return new Send<>(paramsFailed(request, e), null);
        }
        NetworkException failure;
        Throwable cause;
        WireProtocol touched = WireProtocol.GRPC;
        try {
            ProtocolResponse response = adapter.send(request.getMethod(), params, getApiToken());
            applyBaseUrlRotation(response.baseUrl(), rotatable);
            return new Send<>(Result.fromData(request.parseResponse(response.body())), WireProtocol.GRPC);
        } catch (RequestNotSentException | RequestBlockedException e) {
            failure = e;
            cause = e;
            touched = null;
        } catch (NetworkException e) {
            failure = e;
            cause = e;
        } catch (Exception e) {
            failure = new NetworkException("gRPC send failed: " + e.getMessage());
            cause = e;
        } catch (LinkageError e) {
            failure = new NetworkException("gRPC transport is unusable: " + e);
            cause = e;
        }
        PWLog.error(TAG, "gRPC request failed: " + request.getMethod() + ": " + failure.getMessage(), cause);
        return new Send<>(Result.fromException(failure), touched);
    }

    /**
     * The verdict both protocols give a request whose params cannot be built: a transient
     * {@link ConnectionException} without status codes. Such a send has not reached the network.
     */
    @NonNull private static <Response> Result<Response, NetworkException> paramsFailed(
            PushRequest<Response> request, Exception e) {
        PWLog.error(TAG, "Request failed: " + request.getMethod() + ": " + e.getMessage(), e);
        return Result.fromException(new ConnectionException(e.getMessage(), 0, 0));
    }

    /**
     * Runs pre-flight gating and dispatches to {@link #executeRequest} on success.
     * <p>
     * Blocks the request when:
     * <ul>
     *   <li>reverse proxy is required but not configured</li>
     *   <li>no base URL is available</li>
     *   <li>the reverse proxy root does not end with {@code json/1.3/} for a request that declares an API path</li>
     *   <li>the base URL root does not end with {@code json/1.3/} (or is missing) and the request carries no
     *       application code to build the canonical host from, for a request that declares an API path</li>
     *   <li>device data has been wiped ({@code removeAllDeviceData})</li>
     *   <li>server communication is paused via {@link ServerCommunicationManager}</li>
     * </ul>
     * The send counts as having reached the network once the payload is built and the transport is called.
     */
    @NonNull private <Response> Send<Response> sendOverHttp(PushRequest<Response> request, @Nullable String baseUrl) {
        ReverseProxy proxy = reverseProxy;
        if (reverseProxyRequired && proxy == null) {
            return new Send<>(blockedByMissingProxy(request), null);
        }
        String apiPath = request.getApiPath();
        if (apiPath != null && proxy != null && !proxy.url.endsWith(LEGACY_PATH)) {
            return new Send<>(blockedByProxyWithoutLegacyPath(request), null);
        }
        Endpoint endpoint = resolveEndpoint(request, baseUrl, proxy, apiPath);
        if (endpoint == null) {
            // resolveEndpoint has already logged which of the roots failed and why.
            return new Send<>(Result.fromException(new RequestBlockedException("No usable base URL")), null);
        }
        RequestBlockedException gate = blockedByDeviceGates(request);
        if (gate != null) {
            return new Send<>(Result.fromException(gate), null);
        }
        JSONObject payload;
        try {
            payload = buildPayload(request);
        } catch (Exception e) {
            return new Send<>(paramsFailed(request, e), null);
        }
        return new Send<>(executeRequest(request, endpoint, payload), WireProtocol.HTTP);
    }

    /**
     * Performs the HTTP exchange and maps the response to a {@link Result}.
     * <p>
     * A success requires both transport status 200 and Pushwoosh envelope {@code status_code} 200;
     * anything else (including thrown exceptions) is wrapped into a {@link ConnectionException}.
     * On success, the server-provided {@code base_url} is applied via {@link #applyBaseUrlRotation}
     * when the endpoint is rotatable.
     */
    @NonNull private <Response> Result<Response, NetworkException> executeRequest(
            PushRequest<Response> request, Endpoint endpoint, JSONObject payload) {
        Exception exception;
        int statusCode = 0, pushwooshStatusCode = 0;
        try {
            HttpResponse httpResponse = httpTransport.makeRequest(
                    endpoint.url, payload, request.getMethod(), endpoint.headers, getApiToken());

            statusCode = httpResponse.statusCode;

            ParsedEnvelope parsed = parseEnvelope(httpResponse);
            JSONObject envelope = parsed.envelope;
            pushwooshStatusCode = parsed.pushwooshStatusCode;

            if (200 == statusCode && 200 == pushwooshStatusCode) {
                applyBaseUrlRotation(
                        envelope.has("base_url") ? envelope.optString("base_url") : null, endpoint.rotatable);
                return Result.fromData(request.parseResponse(extractResponseBody(envelope)));
            }
            exception = new NetworkException(envelope.toString());
        } catch (Exception ex) {
            exception = ex;
        }
        PWLog.error(TAG, "Request failed: " + exception.getMessage(), exception);
        return Result.fromException(new ConnectionException(exception.getMessage(), statusCode, pushwooshStatusCode));
    }

    /**
     * Extracts the Pushwoosh envelope from an HTTP response.
     * <p>
     * If the body is missing or unparseable, a synthetic envelope is populated with the
     * transport-level status code and message instead.
     */
    @NonNull private static ParsedEnvelope parseEnvelope(HttpResponse httpResponse) {
        JSONObject envelope = new JSONObject();
        int pushwooshStatusCode = 0;
        if (httpResponse.isError()) {
            try {
                envelope.put("status_code", httpResponse.statusCode);
                envelope.put("status_message", httpResponse.statusMessage);
            } catch (JSONException e) {
                PWLog.error(TAG, e.getMessage());
            }
            pushwooshStatusCode = httpResponse.statusCode;
        }
        if (!httpResponse.body.isEmpty()) {
            try {
                envelope = new JSONObject(httpResponse.body);
                pushwooshStatusCode = envelope.getInt("status_code");
            } catch (Exception e) {
                PWLog.error(TAG, "Failed to parse response envelope", e);
            }
        }
        return new ParsedEnvelope(envelope, pushwooshStatusCode);
    }

    /**
     * Applies the server's base URL hint when the address the request used is rotatable.
     * <p>
     * Follows server-side load-balancing hints, the same rule for every protocol. Only the canonical registered
     * URL is rotatable — reverse proxy and caller-supplied URLs are pinned.
     *
     * @param baseUrl the {@code base_url} from the HTTP envelope or the adapter response, {@code null} when absent
     */
    private void applyBaseUrlRotation(@Nullable String baseUrl, boolean rotatable) {
        if (baseUrl != null && rotatable) {
            updateBaseUrl(baseUrl);
        }
    }

    /**
     * Builds the JSON body to send.
     * <p>
     * When {@link PushRequest#shouldWrapRequest()} is {@code true} the params are wrapped
     * as {@code {"request": ...}}; otherwise the raw params are returned as-is.
     */
    @NonNull private static JSONObject buildPayload(PushRequest<?> request) throws JSONException, InterruptedException {
        JSONObject data = request.getParams();
        return request.shouldWrapRequest() ? new JSONObject().put("request", data) : data;
    }

    @NonNull private static JSONObject extractResponseBody(JSONObject envelope) {
        JSONObject responseData = envelope.optJSONObject("response");
        return responseData != null ? responseData : new JSONObject();
    }

    private String getApiToken() {
        return "Token " + registrationPrefs.apiToken().get();
    }

    /**
     * Picks the effective endpoint for the request.
     * <p>
     * Reverse proxy takes precedence; otherwise the caller-supplied base URL is used.
     * Returns {@code null} when no address can be built, after logging which root failed and why.
     * Without an API path the root is the address itself, and it is marked rotatable only when it
     * matches the currently registered {@code baseRequestUrl}. With an API path the address is
     * composed by replacing the root's {@code json/1.3/} tail with the path, and such an address is
     * never rotatable; the proxy root is already known to carry that tail, because
     * {@link #sendOverHttp} refuses the request before it gets here otherwise, so a request routed
     * through a proxy never silently leaves it. A base root that is missing or cannot carry the path
     * is replaced by the canonical host of the request's own application code, with a warning logged
     * naming the fallback address.
     *
     * @param request the request being resolved; supplies the application code for the fallback host
     *     and names the request in the log lines
     * @param proxy the reverse proxy snapshot taken by the caller, {@code null} when not configured
     * @param apiPath the path declared by the request, {@code null} when it is served by the root itself
     */
    @Nullable private <Response> Endpoint resolveEndpoint(
            PushRequest<Response> request,
            @Nullable String callerBaseUrl,
            @Nullable ReverseProxy proxy,
            @Nullable String apiPath) {
        if (apiPath == null) {
            if (proxy != null) {
                return new Endpoint(proxy.url, proxy.headers, false);
            }
            if (TextUtils.isEmpty(callerBaseUrl)) {
                PWLog.error(
                        TAG,
                        "No base URL and no reverse proxy are configured. Request blocked: " + request.getMethod());
                return null;
            }
            boolean rotatable = Objects.equals(callerBaseUrl, baseRequestUrl);
            return new Endpoint(callerBaseUrl, Collections.emptyMap(), rotatable);
        }
        if (proxy != null) {
            return new Endpoint(composeUnderRoot(proxy.url, apiPath), proxy.headers, false);
        }
        if (!TextUtils.isEmpty(callerBaseUrl) && callerBaseUrl.endsWith(LEGACY_PATH)) {
            return new Endpoint(
                    composeUnderRoot(callerBaseUrl, apiPath), Collections.<String, String>emptyMap(), false);
        }
        String appCode = request.getApplicationCode();
        if (TextUtils.isEmpty(appCode)) {
            PWLog.error(
                    TAG,
                    "No base URL ending with " + LEGACY_PATH + " and request " + request.getMethod()
                            + " carries no application code to fall back to. Request blocked");
            return null;
        }
        String fallbackUrl = composeUnderRoot(RegistrationPrefs.canonicalBaseUrl(appCode), apiPath);
        PWLog.warn(
                TAG,
                "No base URL ending with " + LEGACY_PATH + ", request " + request.getMethod() + " uses " + fallbackUrl);
        return new Endpoint(fallbackUrl, Collections.<String, String>emptyMap(), false);
    }

    /**
     * Replaces a root's {@code json/1.3/} tail with {@code apiPath}. The one place that owns this
     * composition rule, shared by the proxy, base-URL and app-code-fallback branches of {@link #resolveEndpoint}.
     */
    @NonNull private static String composeUnderRoot(String root, String apiPath) {
        return root.substring(0, root.length() - LEGACY_PATH.length()) + apiPath;
    }

    private static final class ReverseProxy {
        final String url;
        final Map<String, String> headers;

        ReverseProxy(String url, @Nullable Map<String, String> headers) {
            this.url = url;
            this.headers =
                    headers != null ? Collections.unmodifiableMap(new HashMap<>(headers)) : Collections.emptyMap();
        }
    }

    private static final class Endpoint {
        final String url;
        final Map<String, String> headers;
        final boolean rotatable;

        Endpoint(String url, Map<String, String> headers, boolean rotatable) {
            this.url = url;
            this.headers = headers;
            this.rotatable = rotatable;
        }
    }

    private static final class Send<Response> {
        final Result<Response, NetworkException> result;

        /** The protocol that reached the network, {@code null} when the send did not. */
        @Nullable final WireProtocol touched;

        Send(Result<Response, NetworkException> result, @Nullable WireProtocol touched) {
            this.result = result;
            this.touched = touched;
        }
    }

    private static final class ParsedEnvelope {
        final JSONObject envelope;
        final int pushwooshStatusCode;

        ParsedEnvelope(JSONObject envelope, int pushwooshStatusCode) {
            this.envelope = envelope;
            this.pushwooshStatusCode = pushwooshStatusCode;
        }
    }
}
