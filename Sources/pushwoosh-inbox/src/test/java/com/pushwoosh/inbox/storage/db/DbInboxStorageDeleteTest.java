/*
 *
 * Copyright (c) 2026. Pushwoosh Inc. (http://www.pushwoosh.com)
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

package com.pushwoosh.inbox.storage.db;

import static com.pushwoosh.inbox.storage.db.InboxTestMessages.serviceMessage;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import com.pushwoosh.inbox.internal.data.InboxMessageInternal;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Regression guard for SDK-1230. Message ids used to be joined into a single
 * DELETE ... IN ('...') statement, so a quote inside an id broke the statement
 * (nothing deleted, a full-list merge rolled back) and a crafted id could
 * delete unrelated rows. Ids are now bound parameters, one delete per id.
 */
@RunWith(RobolectricTestRunner.class)
@LooperMode(LooperMode.Mode.LEGACY)
@Config(manifest = Config.NONE)
public class DbInboxStorageDeleteTest {

    private DbInboxStorage storage;

    @Before
    public void setUp() {
        storage = new DbInboxStorage(new InboxDbHelper(RuntimeEnvironment.getApplication()));
    }

    private void store(String... ids) {
        List<InboxMessageInternal> messages = new ArrayList<>();
        for (String id : ids) {
            messages.add(serviceMessage(id));
        }
        storage.mergeState(messages, false);
    }

    @Test
    public void deleteList_withInjectionId_keepsOtherMessages() {
        store("m1", "m2", "m3");
        storage.deleteList(Collections.singleton("x') OR ('1'='1"));
        assertNotNull(storage.getActualInboxMessage("m1"));
        assertNotNull(storage.getActualInboxMessage("m2"));
        assertNotNull(storage.getActualInboxMessage("m3"));
    }

    @Test
    public void deleteList_withQuotedId_deletesOnlyThatMessage() {
        store("before", "a'b", "after");
        storage.deleteList(Collections.singleton("a'b"));
        assertNull(storage.getActualInboxMessage("a'b"));
        assertNotNull(storage.getActualInboxMessage("before"));
        assertNotNull(storage.getActualInboxMessage("after"));
    }

    @Test
    public void fullListMerge_withStoredQuotedIdMissing_deletesItAndStoresNewMessages() {
        store("a'b", "kept");
        storage.mergeState(Arrays.asList(serviceMessage("kept"), serviceMessage("new")), true);
        assertNull(storage.getActualInboxMessage("a'b"));
        assertNotNull(storage.getActualInboxMessage("kept"));
        assertNotNull(storage.getActualInboxMessage("new"));
    }

    @Test
    public void fullListMerge_removingMoreThanThousandMessages_completes() {
        // > 999 so a single IN (?, ...) statement would exceed the old SQLite bind limit
        List<InboxMessageInternal> many = new ArrayList<>();
        for (int i = 0; i < 1001; i++) {
            many.add(serviceMessage("bulk-" + i));
        }
        storage.mergeState(many, false);
        storage.mergeState(Collections.singletonList(serviceMessage("survivor")), true, false);
        assertEquals(1, storage.getTotalCount());
        assertNull(storage.getActualInboxMessage("bulk-0"));
        assertNull(storage.getActualInboxMessage("bulk-1000"));
        assertNotNull(storage.getActualInboxMessage("survivor"));
    }

    @Test
    public void deleteList_moreThanThousandIds_deletesAll() {
        List<InboxMessageInternal> many = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 1001; i++) {
            many.add(serviceMessage("bulk-" + i));
            ids.add("bulk-" + i);
        }
        many.add(serviceMessage("keep"));
        storage.mergeState(many, false);
        storage.deleteList(ids);
        assertEquals(1, storage.getTotalCount());
        assertNotNull(storage.getActualInboxMessage("keep"));
    }

    @Test
    public void deleteList_skipsNullId_andDeletesTheRest() {
        store("m1", "m2", "m3");
        storage.deleteList(Arrays.asList("m1", null, "m2"));
        assertNull(storage.getActualInboxMessage("m1"));
        assertNull(storage.getActualInboxMessage("m2"));
        assertNotNull(storage.getActualInboxMessage("m3"));
    }

    @Test
    public void fullListMerge_keepsQuotedIdPresentInNewList() {
        store("a'b", "old");
        storage.mergeState(Arrays.asList(serviceMessage("a'b"), serviceMessage("new")), true);
        assertNotNull(storage.getActualInboxMessage("a'b"));
        assertNotNull(storage.getActualInboxMessage("new"));
        assertNull(storage.getActualInboxMessage("old"));
    }

    @Test
    public void deleteList_withSqlMetacharacters_deletesOnlyThoseRows() {
        List<String> ids = Arrays.asList("q\"d", "s;DROP TABLE inboxMessage;--", "p%", "u_", "b\\s");
        store("plain");
        store(ids.toArray(new String[0]));
        storage.deleteList(ids);
        for (String id : ids) {
            assertNull(id, storage.getActualInboxMessage(id));
        }
        assertNotNull(storage.getActualInboxMessage("plain"));
        assertEquals(1, storage.getTotalCount());
    }

    @Test
    public void deleteList_withDuplicateAndUnknownIds_deletesOnlyKnownRow() {
        store("m1", "m2");
        storage.deleteList(Arrays.asList("m1", "m1", "missing"));
        assertNull(storage.getActualInboxMessage("m1"));
        assertNotNull(storage.getActualInboxMessage("m2"));
    }
}
