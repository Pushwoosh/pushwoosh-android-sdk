package com.pushwoosh.inbox.internal.action;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mockStatic;

import com.pushwoosh.inbox.data.InboxMessageType;
import com.pushwoosh.inbox.internal.data.InboxMessageInternal;
import com.pushwoosh.internal.richmedia.ResourceAction;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

@RunWith(RobolectricTestRunner.class)
@LooperMode(LooperMode.Mode.LEGACY)
@Config(manifest = Config.NONE)
public class InboxRichMediaActionHashTest {

    private static final String ACTION_PARAMS =
            "{\"rm\":{\"url\":\"https://richmedia.pushwoosh.com/0/6/XXXXX-XXXXX.zip\",\"ts\":\"1784034924\"}}";

    private static InboxMessageInternal.Builder richMediaMessage() {
        return new InboxMessageInternal.Builder()
                .setId("inbox-message-id")
                .setInboxMessageType(InboxMessageType.RICH_MEDIA)
                .setActionParams(ACTION_PARAMS);
    }

    // Verifies that the Inbox message hash is handed to Rich Media together with the descriptor.
    @Test
    public void onActionPerformed_richMediaWithHash_passesInboxMessageHash() {
        InboxMessageInternal message = richMediaMessage().setHash("hash-I").build();

        try (MockedStatic<ResourceAction> resourceAction = mockStatic(ResourceAction.class)) {
            InboxPerformActionStrategyFactory.onActionPerformed(message);

            resourceAction.verify(() -> ResourceAction.performRichMediaAction(anyString(), eq("hash-I")));
        }
    }

    // Verifies that an Inbox message without a hash opens Rich Media with a null hash and does not crash.
    @Test
    public void onActionPerformed_richMediaWithoutHash_passesNull() {
        InboxMessageInternal message = richMediaMessage().build();

        try (MockedStatic<ResourceAction> resourceAction = mockStatic(ResourceAction.class)) {
            InboxPerformActionStrategyFactory.onActionPerformed(message);

            resourceAction.verify(() -> ResourceAction.performRichMediaAction(anyString(), isNull()));
        }
    }
}
