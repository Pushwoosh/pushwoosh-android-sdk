package com.pushwoosh;

import static com.pushwoosh.testutil.ReceiptTime.MINUTE_LATER_MILLIS;
import static com.pushwoosh.testutil.ReceiptTime.MINUTE_LATER_RFC3339;
import static com.pushwoosh.testutil.ReceiptTime.RECEIVED_AT_MILLIS;
import static com.pushwoosh.testutil.ReceiptTime.RECEIVED_AT_RFC3339;
import static com.pushwoosh.testutil.ReceiptTime.RECEIVED_AT_SECONDS;
import static junit.framework.Assert.assertEquals;
import static junit.framework.Assert.assertFalse;
import static junit.framework.Assert.assertTrue;
import static org.mockito.Mockito.when;

import android.os.Bundle;

import androidx.work.Data;
import androidx.work.OneTimeWorkRequest;

import com.pushwoosh.internal.network.ConnectionException;
import com.pushwoosh.internal.network.FakeRequestManager;
import com.pushwoosh.internal.utils.Config;
import com.pushwoosh.internal.utils.MockConfig;
import com.pushwoosh.repository.MessageDeliveredRequest;
import com.pushwoosh.testutil.PlatformTestManager;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.LooperMode;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

@RunWith(RobolectricTestRunner.class)
@LooperMode(LooperMode.Mode.LEGACY)
@org.robolectric.annotation.Config(manifest = "AndroidManifest.xml")
public class MessageDeliveryEventTest {

    // Mocked dependencies
    private PlatformTestManager sdk;
    private FakeRequestManager fake;

    // Test data
    private static final String TEST_HASH = "test_hash_456";
    private static final String TEST_METADATA = "test_metadata";
    private static final String TEST_PUSH_TITLE = "Test Push";
    private static final String TEST_PUSH_MESSAGE = "This is a integration test push message";

    @Before
    public void setUp() {
        Config config = MockConfig.createMock();
        when(config.getLogLevel()).thenReturn("NOISE");
        sdk = new PlatformTestManager(config);
        sdk.onApplicationCreated();
        fake = sdk.getRequestManager();
    }

    @After
    public void tearDown() throws Exception {
        if (sdk != null) {
            sdk.tearDown();
        }
    }

    private Bundle createTestPushBundle() {
        Bundle bundle = new Bundle();
        bundle.putString("p", TEST_HASH);
        bundle.putString("md", TEST_METADATA);
        bundle.putString("pw_msg", "1");
        bundle.putString("title", TEST_PUSH_TITLE);
        bundle.putString("message", TEST_PUSH_MESSAGE);
        return bundle;
    }

    /**
     * Verifies that delivery event flow successfully sends message delivered request.
     * Tests basic message delivery statistics tracking functionality.
     */
    @Test
    public void testDeliveryEventFlowWillCallRequestManager() throws Exception {
        fake.alwaysRespondWith("messageDeliveryEvent", new JSONObject());

        // trigger MessageDeliveryEvent
        Bundle bundle = createTestPushBundle();
        PushwooshMessagingServiceHelper.sendMessageDeliveryEvent(bundle, System.currentTimeMillis());

        sdk.runEnqueuedPushStatistics();

        // Verify PushwooshRequestManager.sendRequestSync was called
        assertEquals(1, fake.count("messageDeliveryEvent"));

        // Verify arguments = MessageDeliveryRequest with correct hash and metadata
        MessageDeliveredRequest request = (MessageDeliveredRequest) fake.last("messageDeliveryEvent").request;
        assertEquals(TEST_HASH, request.getHash());
        assertEquals(TEST_METADATA, request.getMetaData());
        fake.assertAllScripted();
    }

    /**
     * Verifies that delivery event retries on server errors (5xx).
     * Tests WorkManager retry mechanism for transient server failures.
     */
    @Test
    public void testDeliveryEventRetryOnServerError() throws Exception {
        // Given: Mock server error (500) - should trigger retry
        ConnectionException exception = new ConnectionException("Internal Server Error ", 500, 0);
        fake.alwaysFailWith("messageDeliveryEvent", exception);

        // trigger MessageDeliveryEvent
        Bundle bundle = createTestPushBundle();
        PushwooshMessagingServiceHelper.sendMessageDeliveryEvent(bundle, RECEIVED_AT_MILLIS);

        sdk.runEnqueuedPushStatistics();

        // Verify PushwooshRequestManager.sendRequestSync was called
        assertEquals(1, fake.count("messageDeliveryEvent"));

        sdk.runEnqueuedPushStatistics();

        // Check if more attempts were made (WorkManager should retry on 500 error)
        // Count only sendRequestSync calls, not setException calls
        assertEquals("Total requests count mismatch", 2, fake.count("messageDeliveryEvent"));

        // Verify we have 2 same requests and the end
        for (FakeRequestManager.Sent s : fake.all("messageDeliveryEvent")) {
            MessageDeliveredRequest r = (MessageDeliveredRequest) s.request;
            assertEquals(TEST_HASH, r.getHash());
            assertEquals(TEST_METADATA, r.getMetaData());
            assertEquals(Long.valueOf(RECEIVED_AT_SECONDS), r.getReceivedAtUtcSeconds());
            assertEquals(RECEIVED_AT_RFC3339, s.params.getString("receivedAt"));
            assertFalse(s.params.has("timestampUTC"));
        }
        fake.assertAllScripted();
    }

    /**
     * Verifies that delivery event does not retry on client errors (4xx).
     * Tests that permanent client errors are not retried to avoid unnecessary load.
     */
    @Test
    public void testDeliveryEventNoRetryOnClientError() throws Exception {
        // Given: Mock client error (400) - should NOT trigger retry
        ConnectionException clientError = new ConnectionException("Bad Request", 400, 0);
        fake.alwaysFailWith("messageDeliveryEvent", clientError);

        // trigger MessageDeliveryEvent
        Bundle pushBundle = createTestPushBundle();
        PushwooshMessagingServiceHelper.sendMessageDeliveryEvent(pushBundle, System.currentTimeMillis());

        sdk.runEnqueuedPushStatistics();

        // Verify first attempt was made
        assertEquals(1, fake.count("messageDeliveryEvent"));

        MessageDeliveredRequest request = (MessageDeliveredRequest) fake.last("messageDeliveryEvent").request;
        assertEquals(TEST_HASH, request.getHash());
        assertEquals(TEST_METADATA, request.getMetaData());

        sdk.runEnqueuedPushStatistics();

        // Verify no additional attempts were made (should still be exactly 1)
        assertEquals(1, fake.count("messageDeliveryEvent"));
        fake.assertAllScripted();
    }

    @Test
    public void deliveryEventCarriesReceiptTime() throws Exception {
        fake.alwaysRespondWith("messageDeliveryEvent", new JSONObject());

        PushwooshMessagingServiceHelper.sendMessageDeliveryEvent(createTestPushBundle(), RECEIVED_AT_MILLIS);
        sdk.runEnqueuedPushStatistics();

        assertEquals(1, fake.count("messageDeliveryEvent"));
        JSONObject params = fake.last("messageDeliveryEvent").params;
        assertEquals(RECEIVED_AT_RFC3339, params.getString("receivedAt"));
        assertEquals(TEST_HASH, params.getString("hash"));
        assertEquals(TEST_METADATA, params.getString("metaData"));

        Set<String> allowed = new HashSet<>(
                Arrays.asList("application", "hwid", "v", "device_type", "userId", "hash", "metaData", "receivedAt"));
        Iterator<String> keys = params.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            assertTrue("unexpected key " + key, allowed.contains(key));
        }
    }

    @Test
    public void duplicateHashKeepsFirstReceiptTime() throws Exception {
        fake.alwaysRespondWith("messageDeliveryEvent", new JSONObject());

        PushwooshMessagingServiceHelper.sendMessageDeliveryEvent(createTestPushBundle(), RECEIVED_AT_MILLIS);
        PushwooshMessagingServiceHelper.sendMessageDeliveryEvent(createTestPushBundle(), RECEIVED_AT_MILLIS + 60000);
        sdk.runEnqueuedPushStatistics();

        assertEquals(1, fake.count("messageDeliveryEvent"));
        assertEquals(
                RECEIVED_AT_RFC3339, fake.last("messageDeliveryEvent").params.getString("receivedAt"));
    }

    @Test
    public void legacyQueuedWork_sendsWithoutReceivedAt() throws Exception {
        fake.alwaysRespondWith("messageDeliveryEvent", new JSONObject());

        OneTimeWorkRequest legacy = new OneTimeWorkRequest.Builder(PushStatisticsWorker.class)
                .setInputData(new Data.Builder()
                        .putString(PushStatisticsWorker.DATA_EVENT_TYPE, PushStatisticsWorker.EVENT_DELIVERY)
                        .putString(PushStatisticsWorker.DATA_PUSH_HASH, TEST_HASH)
                        .putString(PushStatisticsWorker.DATA_METADATA, TEST_METADATA)
                        .build())
                .build();
        sdk.getWorkManager().enqueue(legacy);
        sdk.runEnqueuedPushStatistics();

        assertEquals(1, fake.count("messageDeliveryEvent"));
        JSONObject params = fake.last("messageDeliveryEvent").params;
        assertFalse(params.has("receivedAt"));
        assertFalse(params.has("timestampUTC"));
        assertEquals(TEST_HASH, params.getString("hash"));
        assertEquals(TEST_METADATA, params.getString("metaData"));
    }

    @Test
    public void twoPushesAMinuteApart_eachCarriesOwnReceiptTime() throws Exception {
        fake.alwaysRespondWith("messageDeliveryEvent", new JSONObject());
        Bundle second = createTestPushBundle();
        second.putString("p", "test_hash_789");

        PushwooshMessagingServiceHelper.sendMessageDeliveryEvent(createTestPushBundle(), RECEIVED_AT_MILLIS);
        PushwooshMessagingServiceHelper.sendMessageDeliveryEvent(second, MINUTE_LATER_MILLIS);
        sdk.runEnqueuedPushStatistics();

        assertEquals(2, fake.count("messageDeliveryEvent"));
        Map<String, String> receivedAtByHash = new HashMap<>();
        for (FakeRequestManager.Sent s : fake.all("messageDeliveryEvent")) {
            receivedAtByHash.put(s.params.getString("hash"), s.params.getString("receivedAt"));
        }
        assertEquals(RECEIVED_AT_RFC3339, receivedAtByHash.get(TEST_HASH));
        assertEquals(MINUTE_LATER_RFC3339, receivedAtByHash.get("test_hash_789"));
    }
}
