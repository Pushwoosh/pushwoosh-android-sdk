package com.pushwoosh;

import static junit.framework.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.mockito.Mockito.when;

import android.os.Bundle;

import com.pushwoosh.internal.network.ConnectionException;
import com.pushwoosh.internal.network.FakeRequestManager;
import com.pushwoosh.internal.utils.Config;
import com.pushwoosh.internal.utils.MockConfig;
import com.pushwoosh.repository.PushStatRequest;
import com.pushwoosh.testutil.PlatformTestManager;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.LooperMode;

@RunWith(RobolectricTestRunner.class)
@LooperMode(LooperMode.Mode.LEGACY)
@org.robolectric.annotation.Config(manifest = "AndroidManifest.xml")
public class PushStatEventTest {

    // Mocked dependencies
    private PlatformTestManager sdk;
    private FakeRequestManager fake;

    // Test data
    private static final String TEST_HASH = "test_hash_789";
    private static final String TEST_HASH_RETRY = "test_hash_retry_890";
    private static final String TEST_METADATA = "test_metadata_open";
    private static final String TEST_PUSH_TITLE = "Test Push Open";
    private static final String TEST_PUSH_MESSAGE = "This is a integration test push open message";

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
        return createTestPushBundle(TEST_HASH);
    }

    private Bundle createTestPushBundle(String hash) {
        Bundle bundle = new Bundle();
        bundle.putString("p", hash);
        bundle.putString("md", TEST_METADATA);
        bundle.putString("pw_msg", "1");
        bundle.putString("title", TEST_PUSH_TITLE);
        bundle.putString("message", TEST_PUSH_MESSAGE);
        return bundle;
    }

    /**
     * Verifies that push stat event flow successfully sends push stat request.
     * Tests basic push open statistics tracking functionality.
     */
    @Test
    public void testPushStatEventFlowWillCallRequestManager() throws Exception {
        fake.alwaysRespondWith("pushStat", new JSONObject());

        // trigger sendPushStat
        Bundle bundle = createTestPushBundle();
        PushwooshMessagingServiceHelper.sendPushStat(bundle);

        sdk.runEnqueuedPushStatistics();

        // Verify PushwooshRequestManager.sendRequestSync was called
        assertEquals(1, fake.count("pushStat"));

        // Verify arguments = PushStatRequest with correct hash and metadata
        PushStatRequest request = (PushStatRequest) fake.last("pushStat").request;
        assertEquals(TEST_HASH, request.getHash());
        assertEquals(TEST_METADATA, request.getMetaData());
        fake.assertAllScripted();
    }

    /**
     * Verifies that push stat event retries on server errors (5xx).
     * Tests WorkManager retry mechanism for transient server failures.
     */
    @Test
    public void testPushStatEventRetryOnServerError() throws Exception {
        // Given: Mock server error (500) - should trigger retry
        ConnectionException exception = new ConnectionException("Internal Server Error ", 500, 0);
        fake.alwaysFailWith("pushStat", exception);

        // trigger sendPushStat
        Bundle bundle = createTestPushBundle();
        PushwooshMessagingServiceHelper.sendPushStat(bundle);

        sdk.runEnqueuedPushStatistics();

        // Verify PushwooshRequestManager.sendRequestSync was called
        assertEquals(1, fake.count("pushStat"));

        sdk.runEnqueuedPushStatistics();

        // Check if more attempts were made (WorkManager should retry on 500 error)
        assertEquals("Total requests count mismatch", 2, fake.count("pushStat"));

        // Verify we have 2 same requests and the end
        for (FakeRequestManager.Sent s : fake.all("pushStat")) {
            PushStatRequest r = (PushStatRequest) s.request;
            assertEquals(TEST_HASH, r.getHash());
            assertEquals(TEST_METADATA, r.getMetaData());
        }
        fake.assertAllScripted();
    }

    /**
     * Verifies that push stat event does not retry on client errors (4xx).
     * Tests that permanent client errors are not retried to avoid unnecessary load.
     */
    @Test
    public void testPushStatEventNoRetryOnClientError() throws Exception {
        // Given: Mock client error (400) - should NOT trigger retry
        ConnectionException clientError = new ConnectionException("Bad Request", 400, 0);
        fake.alwaysFailWith("pushStat", clientError);

        // trigger sendPushStat
        Bundle pushBundle = createTestPushBundle();
        PushwooshMessagingServiceHelper.sendPushStat(pushBundle);

        sdk.runEnqueuedPushStatistics();

        // Verify first attempt was made
        assertEquals(1, fake.count("pushStat"));

        PushStatRequest request = (PushStatRequest) fake.last("pushStat").request;
        assertEquals(TEST_HASH, request.getHash());
        assertEquals(TEST_METADATA, request.getMetaData());

        sdk.runEnqueuedPushStatistics();

        // Verify no additional attempts were made (should still be exactly 1)
        assertEquals(1, fake.count("pushStat"));
        fake.assertAllScripted();
    }

    @Test
    public void pushStat_buttonIdSet_sendsButtonIdParam() throws Exception {
        fake.alwaysRespondWith("pushStat", new JSONObject());

        sdk.getPushwooshRepository().sendPushOpenedSync(TEST_HASH, TEST_METADATA, "cancel_order");

        assertEquals(1, fake.count("pushStat"));
        JSONObject params = fake.last("pushStat").params;
        assertEquals("cancel_order", params.getString("button_id"));
        assertEquals(TEST_HASH, params.getString("hash"));
        fake.assertAllScripted();
    }

    @Test
    public void pushStat_noButtonId_omitsButtonIdParam() throws Exception {
        fake.alwaysRespondWith("pushStat", new JSONObject());

        sdk.getPushwooshRepository().sendPushOpenedSync(TEST_HASH, TEST_METADATA);

        assertEquals(1, fake.count("pushStat"));
        assertFalse(fake.last("pushStat").params.has("button_id"));
        fake.assertAllScripted();
    }
}
