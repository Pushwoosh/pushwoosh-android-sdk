package com.pushwoosh.internal.network;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.instanceOf;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.sameInstance;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.os.Looper;

import androidx.annotation.NonNull;

import com.pushwoosh.function.Result;
import com.pushwoosh.internal.platform.AndroidPlatformModule;
import com.pushwoosh.internal.registrar.PushRegistrar;
import com.pushwoosh.internal.specific.DeviceSpecificProvider;
import com.pushwoosh.internal.specific.TestDeviceSpecific;
import com.pushwoosh.internal.utils.BackgroundExecutor;
import com.pushwoosh.internal.utils.Config;
import com.pushwoosh.internal.utils.MockConfig;
import com.pushwoosh.repository.RegistrationPrefs;
import com.pushwoosh.repository.RepositoryModule;
import com.pushwoosh.repository.RepositoryTestManager;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowLooper;
import org.skyscreamer.jsonassert.JSONAssert;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(RobolectricTestRunner.class)
@org.robolectric.annotation.Config(manifest = "AndroidManifest.xml")
@LooperMode(LooperMode.Mode.LEGACY)
public class PushwooshRequestManagerProtocolTest {
    private static final int TIMEOUT_TEST = 10000;
    private static final long AWAIT_MS = 2000;
    private static final String BASE_URL = "https://requests.test.pushwoosh.local/json/1.3/";
    private static final String ROTATED_URL = "https://x.pushwoosh.com/json/1.3/";
    private static final String OK_BODY = "{\"response\" : {\"result\" : \"http\"}, \"status_code\" : 200}";
    private static final String API_TOKEN = "test-api-token";

    private RegistrationPrefs registrationPrefs;
    private ServerCommunicationManager serverCommunicationManager;
    private FakeHttpTransport transport;
    private FakeProtocolAdapter adapter;
    private ProtocolRouting routing;
    private List<OperationRecord> records;
    private PushwooshRequestManager requestManager;

    private static class MethodRequest extends PushRequest<JSONObject> {
        private final String method;

        MethodRequest(String method) {
            this.method = method;
        }

        @Override
        public String getMethod() {
            return method;
        }

        @NonNull @Override
        protected String getHwid() {
            return "test_hwid";
        }

        @Override
        protected void buildParams(JSONObject params) throws JSONException {
            params.put("tags", new JSONObject().put("color", "blue"));
        }

        @Override
        public JSONObject parseResponse(@NonNull JSONObject response) {
            return response;
        }
    }

    private static class FailingParamsRequest extends PushRequest<JSONObject> {
        private final boolean interrupted;

        FailingParamsRequest(boolean interrupted) {
            this.interrupted = interrupted;
        }

        @Override
        public String getMethod() {
            return "setTags";
        }

        @NonNull @Override
        protected String getHwid() throws InterruptedException {
            if (interrupted) {
                throw new InterruptedException("hwid wait interrupted");
            }
            return "test_hwid";
        }

        @Override
        protected void buildParams(JSONObject params) throws JSONException {
            throw new JSONException("params broken");
        }
    }

    private static final class CallbackCounter {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicBoolean onMain = new AtomicBoolean(true);
        volatile Result<JSONObject, NetworkException> last;

        void process(Result<JSONObject, NetworkException> result) {
            calls.incrementAndGet();
            if (Looper.myLooper() != Looper.getMainLooper()) {
                onMain.set(false);
            }
            last = result;
        }
    }

    @Before
    public void setUp() throws Exception {
        ShadowLog.stream = System.out;

        Config configMock = MockConfig.createMock();
        when(configMock.getRequestUrl()).thenReturn(BASE_URL);
        AndroidPlatformModule.init(RuntimeEnvironment.application, true);

        registrationPrefs = RepositoryTestManager.createRegistrationPrefs(configMock);
        RepositoryModule.setRegistrationPreferences(registrationPrefs);
        registrationPrefs.apiToken().set(API_TOKEN);

        serverCommunicationManager = mock(ServerCommunicationManager.class);
        when(serverCommunicationManager.isServerCommunicationAllowed()).thenReturn(true);

        transport = new FakeHttpTransport();
        adapter = new FakeProtocolAdapter();
        records = Collections.synchronizedList(new ArrayList<>());
        routing = new ProtocolRouting();
        routing.setRecorder(records::add);
        routing.installAdapter(adapter);

        requestManager =
                new PushwooshRequestManager(registrationPrefs, serverCommunicationManager, false, transport, routing);
        requestManager.updateBaseUrl(BASE_URL);

        new DeviceSpecificProvider.Builder()
                .setDeviceSpecific(new TestDeviceSpecific(mock(PushRegistrar.class)))
                .build(true);
    }

    @After
    public void tearDown() {
        RepositoryTestManager.destroyRegistrationPrefs(registrationPrefs);
        RepositoryModule.setRegistrationPreferences(null);
        transport.assertAllScripted();
    }

    private static void awaitAsyncRoundTrip() throws InterruptedException {
        CountDownLatch drained = new CountDownLatch(1);
        BackgroundExecutor.network(drained::countDown);
        assertTrue("network executor did not drain", drained.await(AWAIT_MS, TimeUnit.MILLISECONDS));
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks();
    }

    private static CountDownLatch blockNetworkExecutor() {
        CountDownLatch release = new CountDownLatch(1);
        BackgroundExecutor.network(() -> {
            try {
                release.await(AWAIT_MS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        });
        return release;
    }

    private static JSONObject grpcBody() throws JSONException {
        return new JSONObject().put("result", "grpc");
    }

    private OperationRecord onlyRecord() {
        assertEquals(1, records.size());
        return records.get(0);
    }

    @Test(timeout = TIMEOUT_TEST)
    public void networkModuleManager_listensToProcessRouting() throws Exception {
        ProtocolRouting processRouting = NetworkModule.protocolRouting();
        FakeProtocolAdapter processAdapter = new FakeProtocolAdapter();
        NetworkModule.setRequestManager(null);
        try {
            NetworkModule.init(registrationPrefs, serverCommunicationManager, false);
            processRouting.installAdapter(processAdapter);
            processRouting.setRequestedProtocol(WireProtocol.GRPC);
            processAdapter.respondWith(grpcBody(), null);

            Result<JSONObject, NetworkException> result =
                    NetworkModule.getRequestManager().sendRequestSync(new MethodRequest("setTags"));

            assertTrue(result.isSuccess());
            assertEquals("grpc", result.getData().getString("result"));
            assertEquals(1, processAdapter.count());
        } finally {
            processRouting.setRequestedProtocol(WireProtocol.HTTP);
            processRouting.installAdapter(null);
            processRouting.setRecorder(null);
            NetworkModule.setRequestManager(null);
        }
    }

    @Test(timeout = TIMEOUT_TEST)
    public void defaultIsHttpEvenWithAdapterInstalled() throws Exception {
        transport.respondWith(200, OK_BODY);

        Result<JSONObject, NetworkException> result = requestManager.sendRequestSync(new MethodRequest("setTags"));

        assertTrue(result.isSuccess());
        assertEquals(0, adapter.count());
        assertEquals(1, transport.count());
        OperationRecord record = onlyRecord();
        assertEquals("setTags", record.method());
        assertEquals(WireProtocol.HTTP, record.requested());
        assertEquals(WireProtocol.HTTP, record.actual());
        assertEquals(OperationRecord.Outcome.SUCCESS, record.outcome());
    }

    @Test(timeout = TIMEOUT_TEST)
    public void grpcSelected_supportedMethod_usesAdapterOnly() throws Exception {
        routing.setRequestedProtocol(WireProtocol.GRPC);
        adapter.respondWith(grpcBody(), null);

        Result<JSONObject, NetworkException> result = requestManager.sendRequestSync(new MethodRequest("setTags"));

        assertTrue(result.isSuccess());
        assertEquals("grpc", result.getData().getString("result"));
        assertEquals(1, adapter.count());
        assertEquals(0, transport.count());
        OperationRecord record = onlyRecord();
        assertEquals(WireProtocol.GRPC, record.requested());
        assertEquals(WireProtocol.GRPC, record.actual());
        assertEquals(OperationRecord.Outcome.SUCCESS, record.outcome());
        assertTrue(record.elapsedMillis() >= 0);
        assertTrue("elapsed is a duration, not a clock reading", record.elapsedMillis() < TIMEOUT_TEST);
        assertTrue(record.startedAtMillis() > 0);
    }

    @Test(timeout = TIMEOUT_TEST)
    public void grpcSelected_otherMethod_usesHttp() throws Exception {
        routing.setRequestedProtocol(WireProtocol.GRPC);
        String[] otherMethods = {"applicationOpen", "postEvent"};

        for (String method : otherMethods) {
            transport.respondWith(200, OK_BODY);
            Result<JSONObject, NetworkException> result = requestManager.sendRequestSync(new MethodRequest(method));
            assertTrue(method, result.isSuccess());
        }

        assertEquals(otherMethods.length, transport.count());
        assertEquals(0, adapter.count());
        assertEquals(otherMethods.length, records.size());
        for (int i = 0; i < otherMethods.length; i++) {
            OperationRecord record = records.get(i);
            assertEquals(otherMethods[i], record.method());
            assertEquals(WireProtocol.GRPC, record.requested());
            assertEquals(WireProtocol.HTTP, record.actual());
            assertEquals(OperationRecord.Outcome.SUCCESS, record.outcome());
        }
    }

    @Test(timeout = TIMEOUT_TEST)
    public void grpcSelected_noAdapter_httpOnlyMethodsStayOnHttp() throws Exception {
        routing.installAdapter(null);
        routing.setRequestedProtocol(WireProtocol.GRPC);
        String[] httpOnly = {
            "applicationOpen", "pushStat", "messageDeliveryEvent", "getInApps", "getInboxMessages", "postEvent"
        };

        for (String method : httpOnly) {
            transport.respondWith(200, OK_BODY);
            Result<JSONObject, NetworkException> result = requestManager.sendRequestSync(new MethodRequest(method));
            assertTrue(method, result.isSuccess());
        }

        assertEquals(httpOnly.length, transport.count());
        assertEquals(httpOnly.length, records.size());
        for (int i = 0; i < httpOnly.length; i++) {
            OperationRecord record = records.get(i);
            assertEquals(httpOnly[i], record.method());
            assertEquals(WireProtocol.GRPC, record.requested());
            assertEquals(WireProtocol.HTTP, record.actual());
            assertEquals(OperationRecord.Outcome.SUCCESS, record.outcome());
        }
    }

    @Test(timeout = TIMEOUT_TEST)
    public void grpcSelected_noAdapter_everyExperimentMethodBlocked() throws Exception {
        routing.installAdapter(null);
        routing.setRequestedProtocol(WireProtocol.GRPC);

        for (String method : new String[] {"registerDevice", "setTags"}) {
            Result<JSONObject, NetworkException> result = requestManager.sendRequestSync(new MethodRequest(method));
            assertThat(method, result.getException(), instanceOf(RequestBlockedException.class));
        }

        assertEquals(0, transport.count());
        assertEquals(2, records.size());
        for (OperationRecord record : records) {
            assertEquals(WireProtocol.GRPC, record.requested());
            assertNull(record.actual());
            assertEquals(OperationRecord.Outcome.BLOCKED, record.outcome());
        }
    }

    @Test(timeout = TIMEOUT_TEST)
    public void grpcSelected_reverseProxyRequiredButMissing_blockedWithoutAdapterCall() throws Exception {
        PushwooshRequestManager proxyRequired =
                new PushwooshRequestManager(registrationPrefs, serverCommunicationManager, true, transport, routing);
        proxyRequired.updateBaseUrl(BASE_URL);
        routing.setRequestedProtocol(WireProtocol.GRPC);

        Result<JSONObject, NetworkException> result = proxyRequired.sendRequestSync(new MethodRequest("setTags"));

        assertThat(result.getException(), instanceOf(RequestBlockedException.class));
        assertEquals(0, adapter.count());
        assertEquals(0, transport.count());
        OperationRecord record = onlyRecord();
        assertNull(record.actual());
        assertEquals(OperationRecord.Outcome.BLOCKED, record.outcome());
    }

    @Test(timeout = TIMEOUT_TEST)
    public void grpcSelected_reverseProxy_blocked() throws Exception {
        assertTrue(requestManager.setReverseProxyUrl("https://proxy.example/json/1.3/", null));
        routing.setRequestedProtocol(WireProtocol.GRPC);

        Result<JSONObject, NetworkException> result = requestManager.sendRequestSync(new MethodRequest("setTags"));

        assertFalse(result.isSuccess());
        assertThat(result.getException(), instanceOf(RequestBlockedException.class));
        assertEquals(
                "gRPC transport does not support reverse proxy",
                result.getException().getMessage());
        assertEquals(0, adapter.count());
        assertEquals(0, transport.count());
        assertEquals(OperationRecord.Outcome.BLOCKED, onlyRecord().outcome());
    }

    @Test(timeout = TIMEOUT_TEST)
    public void grpcSelected_communicationStopped_noAdapterCall() throws Exception {
        when(serverCommunicationManager.isServerCommunicationAllowed()).thenReturn(false);
        routing.setRequestedProtocol(WireProtocol.GRPC);

        Result<JSONObject, NetworkException> result = requestManager.sendRequestSync(new MethodRequest("setTags"));

        assertFalse(result.isSuccess());
        assertThat(result.getException(), instanceOf(RequestBlockedException.class));
        assertEquals(0, adapter.count());
        OperationRecord record = onlyRecord();
        assertNull(record.actual());
        assertEquals(OperationRecord.Outcome.BLOCKED, record.outcome());
    }

    @Test(timeout = TIMEOUT_TEST)
    public void grpcSelected_deviceDataRemoved_noAdapterCall() throws Exception {
        registrationPrefs.removeAllDeviceData().set(true);
        routing.setRequestedProtocol(WireProtocol.GRPC);

        Result<JSONObject, NetworkException> result = requestManager.sendRequestSync(new MethodRequest("setTags"));

        assertFalse(result.isSuccess());
        assertThat(result.getException(), instanceOf(RequestBlockedException.class));
        assertEquals(0, adapter.count());
        OperationRecord record = onlyRecord();
        assertNull(record.actual());
        assertEquals(OperationRecord.Outcome.BLOCKED, record.outcome());
    }

    @Test(timeout = TIMEOUT_TEST)
    public void adapterReceivesSameParamsAndAuthorizationAsHttp() throws Exception {
        routing.setRequestedProtocol(WireProtocol.GRPC);
        adapter.respondWith(grpcBody(), null);
        MethodRequest request = new MethodRequest("setTags");

        requestManager.sendRequestSync(request);

        JSONAssert.assertEquals(PushRequestHelper.getParams(request), adapter.last().params, true);
        assertEquals("Token " + API_TOKEN, adapter.last().authorization);
        assertEquals("setTags", adapter.last().method);
    }

    @Test(timeout = TIMEOUT_TEST)
    public void adapterConnectionException_returnedUnchanged() throws Exception {
        routing.setRequestedProtocol(WireProtocol.GRPC);
        ConnectionException failure = new ConnectionException("unavailable", 0, 0);
        adapter.failWith(failure);

        Result<JSONObject, NetworkException> result = requestManager.sendRequestSync(new MethodRequest("setTags"));

        assertFalse(result.isSuccess());
        assertThat(result.getException(), sameInstance((NetworkException) failure));
        assertTrue(((ConnectionException) result.getException()).isTransient());
        OperationRecord record = onlyRecord();
        assertEquals(WireProtocol.GRPC, record.actual());
        assertEquals(OperationRecord.Outcome.FAILED, record.outcome());
        assertEquals("unavailable", record.detail());
    }

    @Test(timeout = TIMEOUT_TEST)
    public void adapterRuntimeException_terminalNetworkException() throws Exception {
        routing.setRequestedProtocol(WireProtocol.GRPC);
        adapter.failWith(new IllegalStateException("boom"));

        Result<JSONObject, NetworkException> result = requestManager.sendRequestSync(new MethodRequest("setTags"));

        assertFalse(result.isSuccess());
        assertThat(result.getException(), instanceOf(NetworkException.class));
        assertThat(result.getException(), not(instanceOf(ConnectionException.class)));
        assertEquals("gRPC send failed: boom", result.getException().getMessage());
        assertEquals(OperationRecord.Outcome.FAILED, onlyRecord().outcome());
        assertEquals(WireProtocol.GRPC, onlyRecord().actual());
    }

    @Test(timeout = TIMEOUT_TEST)
    public void adapterNotSent_failedTerminalWithoutActualProtocol() throws Exception {
        routing.setRequestedProtocol(WireProtocol.GRPC);
        RequestNotSentException failure = new RequestNotSentException("unsupported field for setTags: extra");
        adapter.failWith(failure);

        Result<JSONObject, NetworkException> result = requestManager.sendRequestSync(new MethodRequest("setTags"));

        assertThat(result.getException(), sameInstance((NetworkException) failure));
        assertThat(result.getException(), not(instanceOf(ConnectionException.class)));
        OperationRecord record = onlyRecord();
        assertEquals(WireProtocol.GRPC, record.requested());
        assertNull(record.actual());
        assertEquals(OperationRecord.Outcome.FAILED, record.outcome());
        assertEquals("unsupported field for setTags: extra", record.detail());
    }

    @Test(timeout = TIMEOUT_TEST)
    public void adapterBlocked_recordedBlockedWithoutActualProtocol() throws Exception {
        routing.setRequestedProtocol(WireProtocol.GRPC);
        RequestBlockedException failure = new RequestBlockedException("refused locally");
        adapter.failWith(failure);

        Result<JSONObject, NetworkException> result = requestManager.sendRequestSync(new MethodRequest("setTags"));

        assertThat(result.getException(), sameInstance((NetworkException) failure));
        OperationRecord record = onlyRecord();
        assertNull(record.actual());
        assertEquals(OperationRecord.Outcome.BLOCKED, record.outcome());
    }

    @Test(timeout = TIMEOUT_TEST)
    public void adapterLinkageError_terminalFailureCallbackDeliveredOnce() throws Exception {
        routing.setRequestedProtocol(WireProtocol.GRPC);
        adapter.failWith(new NoClassDefFoundError("io/grpc/ManagedChannel"));
        CallbackCounter counter = new CallbackCounter();

        requestManager.sendRequest(new MethodRequest("setTags"), counter::process);
        awaitAsyncRoundTrip();

        assertEquals(1, counter.calls.get());
        assertTrue("callback ran off the main looper", counter.onMain.get());
        assertThat(counter.last.getException(), instanceOf(NetworkException.class));
        assertThat(counter.last.getException(), not(instanceOf(ConnectionException.class)));
        assertTrue(
                counter.last.getException().getMessage(),
                counter.last.getException().getMessage().contains("io/grpc/ManagedChannel"));
        OperationRecord record = onlyRecord();
        assertEquals(OperationRecord.Outcome.FAILED, record.outcome());
        assertEquals(0, transport.count());
    }

    @Test(timeout = TIMEOUT_TEST)
    public void baseUrlFromAdapter_rotatesLikeHttp() throws Exception {
        routing.setRequestedProtocol(WireProtocol.GRPC);
        adapter.respondWith(grpcBody(), ROTATED_URL).respondWith(grpcBody(), "https://y.pushwoosh.com/json/1.3/");

        requestManager.sendRequestSync(new MethodRequest("setTags"));

        assertEquals(ROTATED_URL, registrationPrefs.baseUrl().get());
        transport.respondWith(200, OK_BODY);
        requestManager.sendRequestSync(new MethodRequest("applicationOpen"));
        assertEquals(ROTATED_URL, transport.last().url);

        CallbackCounter counter = new CallbackCounter();
        requestManager.sendRequest(new MethodRequest("setTags"), "https://pinned.example/json/1.3/", counter::process);
        awaitAsyncRoundTrip();

        assertEquals(1, counter.calls.get());
        assertTrue(counter.last.isSuccess());
        assertEquals(ROTATED_URL, registrationPrefs.baseUrl().get());
    }

    @Test(timeout = TIMEOUT_TEST)
    public void asyncSendKeepsProtocolCapturedAtEntry() throws Exception {
        adapter.respondWith(grpcBody(), null);
        routing.setRequestedProtocol(WireProtocol.GRPC);
        CountDownLatch release = blockNetworkExecutor();
        try {
            requestManager.sendRequest(new MethodRequest("setTags"));
            routing.setRequestedProtocol(WireProtocol.HTTP);
        } finally {
            release.countDown();
        }
        awaitAsyncRoundTrip();

        assertEquals(1, adapter.count());
        assertEquals(0, transport.count());
        OperationRecord record = onlyRecord();
        assertEquals(WireProtocol.GRPC, record.requested());
        assertEquals(WireProtocol.GRPC, record.actual());
    }

    @Test(timeout = TIMEOUT_TEST)
    public void switchDuringInFlightCall_noRetryNoDuplicate() throws Exception {
        adapter.respondWith(grpcBody(), null);
        adapter.blockNextSend();
        transport.respondWith(200, OK_BODY);
        routing.setRequestedProtocol(WireProtocol.GRPC);
        CallbackCounter grpcCallback = new CallbackCounter();
        CallbackCounter httpCallback = new CallbackCounter();

        try {
            requestManager.sendRequest(new MethodRequest("setTags"), grpcCallback::process);
            assertTrue("adapter was not entered", adapter.awaitEntered());
            routing.setRequestedProtocol(WireProtocol.HTTP);
            requestManager.sendRequest(new MethodRequest("setTags"), httpCallback::process);
        } finally {
            adapter.release();
        }
        awaitAsyncRoundTrip();

        assertEquals(1, adapter.count());
        assertEquals(1, transport.count());
        assertEquals(1, grpcCallback.calls.get());
        assertEquals(1, httpCallback.calls.get());
        assertTrue(grpcCallback.last.isSuccess());
        assertTrue(httpCallback.last.isSuccess());
        assertEquals(2, records.size());
        assertEquals(WireProtocol.GRPC, records.get(0).actual());
        assertEquals(WireProtocol.HTTP, records.get(1).requested());
        assertEquals(WireProtocol.HTTP, records.get(1).actual());
    }

    @Test(timeout = TIMEOUT_TEST)
    public void recorderException_doesNotBreakSend() throws Exception {
        routing.setRecorder(record -> {
            throw new IllegalStateException("recorder failure");
        });
        routing.setRequestedProtocol(WireProtocol.GRPC);
        adapter.respondWith(grpcBody(), null);

        Result<JSONObject, NetworkException> result = requestManager.sendRequestSync(new MethodRequest("setTags"));

        assertTrue(result.isSuccess());
        assertThat(result.getException(), is(nullValue()));
        assertEquals(1, adapter.count());
    }

    @Test(timeout = TIMEOUT_TEST)
    public void paramsJsonFailure_sameTransientVerdictOnBothProtocols() throws Exception {
        Result<JSONObject, NetworkException> http = requestManager.sendRequestSync(new FailingParamsRequest(false));
        routing.setRequestedProtocol(WireProtocol.GRPC);
        Result<JSONObject, NetworkException> grpc = requestManager.sendRequestSync(new FailingParamsRequest(false));

        assertThat(http.getException(), instanceOf(ConnectionException.class));
        assertThat(grpc.getException(), instanceOf(ConnectionException.class));
        assertTrue(((ConnectionException) grpc.getException()).isTransient());
        assertEquals(http.getException().getMessage(), grpc.getException().getMessage());
        assertEquals(0, adapter.count());
        assertEquals(0, transport.count());
        assertEquals(2, records.size());
        for (OperationRecord record : records) {
            assertEquals(OperationRecord.Outcome.FAILED, record.outcome());
            assertNull(record.method() + " over " + record.requested(), record.actual());
        }
    }

    @Test(timeout = TIMEOUT_TEST)
    public void paramsInterrupted_grpc_transientAndInterruptFlagRestored() throws Exception {
        routing.setRequestedProtocol(WireProtocol.GRPC);
        try {
            Result<JSONObject, NetworkException> result =
                    requestManager.sendRequestSync(new FailingParamsRequest(true));

            assertThat(result.getException(), instanceOf(ConnectionException.class));
            assertTrue(((ConnectionException) result.getException()).isTransient());
            assertTrue("interrupt flag was swallowed", Thread.currentThread().isInterrupted());
            assertEquals(0, adapter.count());
            OperationRecord record = onlyRecord();
            assertEquals(OperationRecord.Outcome.FAILED, record.outcome());
            assertNull(record.actual());
        } finally {
            Thread.interrupted();
        }
    }

    @Test(timeout = TIMEOUT_TEST)
    public void sendThrowsUnchecked_recordedFailedAndRethrown() {
        MethodRequest request = new MethodRequest("setTags") {
            @Override
            public String getApiPath() {
                throw new IllegalStateException("broken request");
            }
        };

        try {
            requestManager.sendRequestSync(request);
            fail("the unchecked exception must reach the caller");
        } catch (IllegalStateException e) {
            assertEquals("broken request", e.getMessage());
        }

        OperationRecord record = onlyRecord();
        assertEquals("setTags", record.method());
        assertEquals(OperationRecord.Outcome.FAILED, record.outcome());
        assertNull(record.actual());
        assertEquals("send ended with an unexpected exception", record.detail());
        assertEquals(0, transport.count());
    }
}
