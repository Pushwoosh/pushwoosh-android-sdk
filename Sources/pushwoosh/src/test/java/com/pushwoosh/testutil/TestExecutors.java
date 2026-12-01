package com.pushwoosh.testutil;

import static org.junit.Assert.assertTrue;

import com.pushwoosh.internal.utils.BackgroundExecutor;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public final class TestExecutors {
    private TestExecutors() {}

    /**
     * Blocks until every task already queued on the network executor has finished.
     */
    public static void awaitNetworkExecutor() throws InterruptedException {
        CountDownLatch latch = new CountDownLatch(1);
        BackgroundExecutor.network(latch::countDown);
        assertTrue("network executor did not drain", latch.await(5, TimeUnit.SECONDS));
    }
}
