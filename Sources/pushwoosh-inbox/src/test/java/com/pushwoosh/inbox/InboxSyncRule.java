package com.pushwoosh.inbox;

import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.SharedPreferences;

import com.pushwoosh.function.Result;
import com.pushwoosh.inbox.data.InboxMessage;
import com.pushwoosh.inbox.internal.InboxConfig;
import com.pushwoosh.inbox.internal.PushwooshInboxModule;
import com.pushwoosh.inbox.repository.InboxRepository;
import com.pushwoosh.inbox.storage.db.DbInboxStorage;
import com.pushwoosh.inbox.storage.db.InboxDbHelper;
import com.pushwoosh.internal.event.EventBus;
import com.pushwoosh.internal.network.NetworkModule;
import com.pushwoosh.internal.network.PushRequest;
import com.pushwoosh.internal.network.RequestManager;
import com.pushwoosh.internal.platform.AndroidPlatformModule;
import com.pushwoosh.internal.preference.PreferenceStringValue;
import com.pushwoosh.repository.RegistrationPrefs;
import com.pushwoosh.repository.RepositoryModule;

import org.json.JSONObject;
import org.junit.rules.ExternalResource;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowLooper;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Inbox sync against a real repository and storage with a mocked {@link RequestManager} as the only seam.
 * Resets the static SDK state it touches after each test. Requires Robolectric in LEGACY looper mode.
 */
public final class InboxSyncRule extends ExternalResource {

    private static final String[] MODULE_STATICS = {"sInboxRepository", "sInboxStorage", "sInboxDbHelper", "sPrefs"};

    private SharedPreferences prefs;
    private long defaultUpdateTime;
    private RequestManager requestManager;
    private DbInboxStorage storage;

    @Override
    protected void before() {
        AndroidPlatformModule.init(RuntimeEnvironment.getApplication(), true);
        prefs = RuntimeEnvironment.getApplication().getSharedPreferences("pwInbox", Context.MODE_PRIVATE);
        prefs.edit().clear().commit();

        RegistrationPrefs registrationPrefs = mock(RegistrationPrefs.class);
        when(registrationPrefs.userId()).thenReturn(new PreferenceStringValue(null, "userId", null));
        RepositoryModule.setRegistrationPreferences(registrationPrefs);

        defaultUpdateTime = InboxConfig.getInboxUpdateTime();
        InboxConfig.setInboxUpdateTime(0);
    }

    @Override
    protected void after() {
        InboxConfig.setInboxUpdateTime(defaultUpdateTime);
        NetworkModule.setRequestManager(null);
        RepositoryModule.setRegistrationPreferences(null);
        EventBus.clearSubscribersMap();
        for (String name : MODULE_STATICS) {
            setModuleStatic(name, null);
        }
    }

    /**
     * Syncs the inbox with a server that answers every synchronous request with {@code responseBody}.
     * The synced repository becomes the one {@link PushwooshInbox} works with.
     *
     * @return messages the sync delivered to the app
     */
    public Collection<InboxMessage> sync(String responseBody) throws Exception {
        requestManager = mock(RequestManager.class);
        when(requestManager.sendRequestSync(any())).thenAnswer(invocation -> {
            PushRequest<?> request = invocation.getArgument(0);
            return Result.fromData(request.parseResponse(new JSONObject(responseBody)));
        });
        NetworkModule.setRequestManager(requestManager);

        storage = new DbInboxStorage(new InboxDbHelper(RuntimeEnvironment.getApplication()));
        InboxRepository repository = new InboxRepository(storage, prefs);
        setModuleStatic("sInboxRepository", repository);

        CountDownLatch done = new CountDownLatch(1);
        List<Collection<InboxMessage>> loaded = new ArrayList<>();
        repository.loadMessages(
                result -> {
                    loaded.add(result.getData());
                    done.countDown();
                },
                null,
                -1);
        long deadline = System.currentTimeMillis() + 10_000;
        while (done.getCount() > 0 && System.currentTimeMillis() < deadline) {
            ShadowLooper.shadowMainLooper().idle();
            Thread.sleep(10);
        }
        assertTrue("inbox sync did not finish in time", done.await(1, TimeUnit.SECONDS));
        return loaded.get(0);
    }

    /** The mocked network of the last {@link #sync}; inspect it for the requests the SDK sent. */
    public RequestManager requestManager() {
        return requestManager;
    }

    /** The storage behind the last {@link #sync}. */
    public DbInboxStorage storage() {
        return storage;
    }

    private static void setModuleStatic(String name, Object value) {
        try {
            Field field = PushwooshInboxModule.class.getDeclaredField(name);
            field.setAccessible(true);
            field.set(null, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot reset PushwooshInboxModule." + name, e);
        }
    }
}
