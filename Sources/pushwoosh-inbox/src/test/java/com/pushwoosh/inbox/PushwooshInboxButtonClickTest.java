/*
 *
 * Copyright (c) 2017. Pushwoosh Inc. (http://www.pushwoosh.com)
 *
 * Permission is hereby granted, free of charge, to any person obtaining
 * a copy of this software and associated documentation files (the
 * "Software"), to deal in the Software without restriction, including
 * without limitation the rights to use, copy, modify, merge, publish,
 * distribute, sublicense, and/or sell copies of the Software, and to
 * permit persons to whom the Software is furnished to do so, subject to
 * the following conditions:
 *
 * (i) the original and/or modified Software should be used exclusively to work with Pushwoosh services,
 *
 * (ii) the above copyright notice and this permission notice shall be
 * included in all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
 * EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
 * MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
 * NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE
 * LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION
 * OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */

package com.pushwoosh.inbox;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.pushwoosh.inbox.data.InboxMessage;
import com.pushwoosh.inbox.data.InboxMessageType;
import com.pushwoosh.inbox.internal.data.InboxMessageImpl;
import com.pushwoosh.inbox.internal.data.InboxMessageInternal;
import com.pushwoosh.inbox.internal.data.InboxMessageSource;
import com.pushwoosh.inbox.internal.data.InboxMessageStatus;
import com.pushwoosh.inbox.storage.data.MergeResult;
import com.pushwoosh.internal.network.InboxRequestParams;
import com.pushwoosh.internal.network.PushRequest;
import com.pushwoosh.internal.network.RequestManager;
import com.pushwoosh.internal.utils.BackgroundExecutor;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.invocation.Invocation;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * What goes over the wire when the app reports a click on an inbox card button: a real repository
 * and storage with a mocked {@link RequestManager}.
 */
@RunWith(RobolectricTestRunner.class)
@LooperMode(LooperMode.Mode.LEGACY)
@Config(manifest = Config.NONE)
public class PushwooshInboxButtonClickTest {

    private static final String U3 = "{\"u\":{\"buttons\":["
            + "{\"id\":\"0\",\"title\":\"Copy code\",\"action\":\"copy\",\"copy_text\":\"WEEKEND20\"},"
            + "{\"id\":\"1\",\"title\":\"Go to catalog\",\"action\":\"open\",\"url\":\"https://example.com/catalog\"},"
            + "{\"id\":\"2\",\"title\":\"Remind later\",\"action\":\"custom\",\"data\":{\"remind\":\"1d\"}}]}}";

    @Rule
    public final InboxSyncRule inbox = new InboxSyncRule();

    private String listBody(String... actionParamsJson) {
        List<String> messages = new ArrayList<>();
        for (int i = 0; i < actionParamsJson.length; i++) {
            messages.add("{\"inbox_id\":\"m" + (i + 1) + "\",\"order\":\"" + (10 + i)
                    + "\",\"rt\":\"99999999999\",\"text\":\"Hello\",\"action_type\":0,\"status\":1,\"hash\":\"h"
                    + (i + 1) + "\",\"action_params\":"
                    + JSONObject.quote(actionParamsJson[i]) + "}");
        }
        return "{\"messages\":[" + String.join(",", messages) + "],\"deleted\":[],\"new_inbox\":1}";
    }

    private void sync(String... actionParamsJson) throws Exception {
        inbox.sync(listBody(actionParamsJson));
    }

    private List<JSONObject> sentStatuses(Runnable action) throws Exception {
        // Open and click run on separate pool jobs. Join both even when no request is expected.
        ArgumentCaptor<Runnable> jobs = ArgumentCaptor.forClass(Runnable.class);
        try (MockedStatic<BackgroundExecutor> executor = mockStatic(BackgroundExecutor.class)) {
            action.run();
            executor.verify(() -> BackgroundExecutor.executeOnPool(jobs.capture()), atLeastOnce());
            executor.verifyNoMoreInteractions();
        }
        CompletableFuture<?>[] updates = jobs.getAllValues().stream()
                .map(job -> CompletableFuture.runAsync(job, BackgroundExecutor::executeOnPool))
                .toArray(CompletableFuture[]::new);
        CompletableFuture.allOf(updates).get(5, TimeUnit.SECONDS);
        return statusesOf(sentStatusRequests());
    }

    private List<PushRequest<?>> sentStatusRequests() {
        List<PushRequest<?>> requests = new ArrayList<>();
        for (Invocation invocation : mockingDetails(inbox.requestManager()).getInvocations()) {
            if (invocation.getMethod().getName().equals("sendRequest")) {
                requests.add((PushRequest<?>) invocation.getArgument(0));
            }
        }
        return requests;
    }

    private static List<JSONObject> statusesOf(List<PushRequest<?>> requests) throws Exception {
        List<JSONObject> statuses = new ArrayList<>();
        for (PushRequest<?> request : requests) {
            if ("inboxStatus".equals(request.getMethod())) {
                statuses.add(InboxRequestParams.of(request));
            }
        }
        return statuses;
    }

    private static List<Integer> codes(List<JSONObject> statuses) {
        List<Integer> codes = new ArrayList<>();
        for (JSONObject status : statuses) {
            codes.add(status.optInt("status"));
        }
        Collections.sort(codes);
        return codes;
    }

    private static void assertNoClick(List<JSONObject> statuses) {
        assertFalse(
                "unexpected click among statuses " + codes(statuses),
                codes(statuses).contains(6));
    }

    private InboxMessage stored(String code) {
        InboxMessageInternal internal = inbox.storage().getActualInboxMessage(code);
        return internal == null ? null : new InboxMessageImpl(internal);
    }

    @Test
    public void click_sendsStatus6WithStringButtonIdAndHash() throws Exception {
        sync(U3);

        List<JSONObject> statuses = sentStatuses(() -> PushwooshInbox.reportButtonClick("m1", "1"));

        JSONObject click = null;
        for (JSONObject status : statuses) {
            if (status.optInt("status") == 6) {
                click = status;
            }
        }
        assertNotNull("no status 6 request was sent", click);
        assertTrue(click.get("button_id") instanceof String);
        assertEquals("1", click.get("button_id"));
        assertEquals("h1", click.get("hash"));
        assertEquals("10", click.get("inbox_code"));
    }

    @Test
    public void firstClickOnUnopened_alsoSendsOpen_andMarksOpened() throws Exception {
        sync(U3);

        List<JSONObject> statuses = sentStatuses(() -> PushwooshInbox.reportButtonClick("m1", "0"));

        assertEquals(Arrays.asList(3, 6), codes(statuses));
        assertTrue(stored("m1").isRead());
    }

    @Test
    public void twoClicks_sendTwoClicksAndOneOpen() throws Exception {
        sync(U3);

        List<JSONObject> statuses = sentStatuses(() -> {
            PushwooshInbox.reportButtonClick("m1", "0");
            PushwooshInbox.reportButtonClick("m1", "0");
        });

        assertEquals(Arrays.asList(3, 6, 6), codes(statuses));
        for (JSONObject status : statuses) {
            if (status.optInt("status") == 6) {
                assertEquals("0", status.get("button_id"));
            }
        }
    }

    @Test
    public void unknownCode_sendsNothing() throws Exception {
        sync(U3);

        sentStatuses(() -> PushwooshInbox.reportButtonClick("nope", "1"));

        verify(inbox.requestManager(), never()).sendRequest(any());
    }

    @Test
    public void idNotInButtons_sendsNoClick() throws Exception {
        String unexecutable2 = "{\"u\":{\"buttons\":["
                + "{\"id\":\"0\",\"title\":\"Go\",\"action\":\"open\",\"url\":\"https://a.b\"},"
                + "{\"id\":\"2\",\"title\":\"Broken\",\"action\":\"copy\"}]}}";
        sync(U3, unexecutable2);

        List<JSONObject> statuses = sentStatuses(() -> {
            PushwooshInbox.reportButtonClick("m1", "5");
            PushwooshInbox.reportButtonClick("m2", "2");
        });

        assertNoClick(statuses);
    }

    @Test
    public void oldButtonsMessage_sendsNoClick() throws Exception {
        sync("{\"u\":{\"buttons\":[{\"title\":\"Site\",\"url\":\"https://a.b\"}]}}");

        assertNoClick(sentStatuses(() -> PushwooshInbox.reportButtonClick("m1", "0")));
    }

    @Test
    public void pushOnlyMessage_sendsNoClick() throws Exception {
        sync(U3);
        long now = TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis());
        Collection<InboxMessageInternal> push = Collections.singleton(new InboxMessageInternal.Builder()
                .setId("push1")
                .setOrder(now)
                .setSendDate(now)
                .setExpiredDate(now + TimeUnit.DAYS.toSeconds(14))
                .setTitle("title")
                .setMessage("message")
                .setInboxMessageType(InboxMessageType.PLAIN)
                .setInboxMessageStatus(InboxMessageStatus.DELIVERED)
                .setActionParams(U3)
                .setSource(InboxMessageSource.PUSH)
                .build());
        inbox.storage().mergeState(push, false);
        assertNotNull("the push message must be in the storage", stored("push1"));

        assertTrue(sentStatuses(() -> PushwooshInbox.reportButtonClick("push1", "0"))
                .isEmpty());
    }

    private MergeResult latePush(String code, String hash) {
        long now = TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis());
        // A push carries no server order, so the row built from it has order 0.
        return inbox.storage()
                .mergeState(
                        Collections.singleton(new InboxMessageInternal.Builder()
                                .setId(code)
                                .setSendDate(now)
                                .setExpiredDate(now + TimeUnit.DAYS.toSeconds(14))
                                .setTitle("title")
                                .setMessage("message")
                                .setHash(hash)
                                .setInboxMessageType(InboxMessageType.PLAIN)
                                .setInboxMessageStatus(InboxMessageStatus.DELIVERED)
                                .setActionParams(U3)
                                .setSource(InboxMessageSource.PUSH)
                                .build()),
                        false);
    }

    @Test
    public void latePushOfSyncedMessage_stillSendsClicks() throws Exception {
        sync(U3);
        latePush("m1", "h1");

        List<JSONObject> statuses = sentStatuses(() -> {
            PushwooshInbox.reportButtonClick("m1", "0");
            PushwooshInbox.reportButtonClick("m1", "0");
        });

        assertEquals(Arrays.asList(3, 6, 6), codes(statuses));
        for (JSONObject status : statuses) {
            assertEquals("10", status.get("inbox_code"));
        }
    }

    @Test
    public void latePushOfOpenedSyncedMessage_leavesTheServerRowAlone() throws Exception {
        sync(U3);
        assertEquals(Collections.singletonList(3), codes(sentStatuses(() -> PushwooshInbox.markMessageOpened("m1"))));

        MergeResult merge = latePush("m1", "h1");

        InboxMessageInternal row = inbox.storage().getActualInboxMessage("m1");
        assertEquals(InboxMessageSource.SERVICE, row.getSource());
        assertEquals(10, row.getOrder());
        assertEquals(InboxMessageStatus.OPEN, row.getInboxMessageStatus());
        assertTrue(merge.getUpdatedItems().isEmpty());
        assertTrue(merge.getIncorrectNetworkStatus().isEmpty());
    }

    @Test
    public void clickAfterOpen_keepsLocalStatusOpen() throws Exception {
        sync(U3);

        List<JSONObject> statuses = sentStatuses(() -> {
            PushwooshInbox.markMessageOpened("m1");
            PushwooshInbox.reportButtonClick("m1", "1");
        });

        assertEquals(Arrays.asList(3, 6), codes(statuses));
        assertTrue(stored("m1").isRead());
    }
}
