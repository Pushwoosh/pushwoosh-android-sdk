package com.pushwoosh.inbox;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.os.Bundle;

import com.pushwoosh.inbox.data.InboxButton;
import com.pushwoosh.inbox.data.InboxButtonAction;
import com.pushwoosh.inbox.data.InboxMessage;
import com.pushwoosh.inbox.internal.data.InboxButtonParser;
import com.pushwoosh.inbox.internal.data.InboxMessageImpl;
import com.pushwoosh.inbox.internal.data.InboxMessageInternal;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;

/**
 * What an app sees in InboxMessage.getButtons() for the action_params the server sends: the message goes
 * through a real sync, real storage and the real model; only the network is a seam.
 */
@RunWith(RobolectricTestRunner.class)
@LooperMode(LooperMode.Mode.LEGACY)
@Config(manifest = Config.NONE)
public class InboxMessageButtonsTest {

    private static final String U3 = "{\"buttons\":["
            + "{\"id\":\"0\",\"title\":\"Copy code\",\"text_color\":\"#FFFFFF\",\"bg_color\":\"#1A73E8\","
            + "\"action\":\"copy\",\"copy_text\":\"WEEKEND20\"},"
            + "{\"id\":\"1\",\"title\":\"Go to catalog\",\"action\":\"open\",\"url\":\"https://example.com/catalog\"},"
            + "{\"id\":\"2\",\"title\":\"Remind later\",\"action\":\"custom\",\"data\":{\"remind\":\"1d\"}}]}";

    @Rule
    public final InboxSyncRule inbox = new InboxSyncRule();

    private InboxMessage loadOneRaw(String actionParamsField) throws Exception {
        String message = "{\"inbox_id\":\"m1\",\"order\":\"10\",\"rt\":\"99999999999\",\"text\":\"Hello\","
                + "\"action_type\":0,\"status\":1,\"hash\":\"h1\"" + actionParamsField + "}";
        Collection<InboxMessage> messages =
                inbox.sync("{\"messages\":[" + message + "],\"deleted\":[],\"new_inbox\":1}");
        assertEquals(1, messages.size());
        return messages.iterator().next();
    }

    private InboxMessage loadOne(String actionParamsJson) throws Exception {
        return loadOneRaw(",\"action_params\":" + JSONObject.quote(actionParamsJson));
    }

    private InboxMessage loadOneWithU(String uJson) throws Exception {
        return loadOne("{\"u\":" + uJson + "}");
    }

    private static List<String> ids(List<InboxButton> buttons) {
        List<String> ids = new ArrayList<>();
        for (InboxButton button : buttons) {
            ids.add(button.getId());
        }
        return ids;
    }

    private static String buttonsU(String... buttons) {
        return "{\"buttons\":[" + String.join(",", buttons) + "]}";
    }

    private static String open(String id, String url) {
        return "{\"id\":\"" + id + "\",\"title\":\"Go\",\"action\":\"open\",\"url\":" + JSONObject.quote(url) + "}";
    }

    @Test
    public void serverMessage_threeButtons_exposedWithAllFields() throws Exception {
        List<InboxButton> buttons = loadOneWithU(U3).getButtons();

        assertEquals(Arrays.asList("0", "1", "2"), ids(buttons));
        InboxButton copy = buttons.get(0);
        assertEquals(InboxButtonAction.COPY, copy.getAction());
        assertEquals("Copy code", copy.getTitle());
        assertEquals("WEEKEND20", copy.getCopyText());
        assertEquals(Integer.valueOf(0xFFFFFFFF), copy.getTextColor());
        assertEquals(Integer.valueOf(0xFF1A73E8), copy.getBackgroundColor());
        InboxButton open = buttons.get(1);
        assertEquals(InboxButtonAction.OPEN, open.getAction());
        assertEquals("https://example.com/catalog", open.getUrl());
        assertNull(open.getTextColor());
        assertNull(open.getBackgroundColor());
        InboxButton custom = buttons.get(2);
        assertEquals(InboxButtonAction.CUSTOM, custom.getAction());
        assertEquals("1d", custom.getData().getString("remind"));
        assertNotSame(custom.getData(), custom.getData());
    }

    @Test
    public void serverMessage_uAsJsonString_sameButtons() throws Exception {
        List<InboxButton> buttons = loadOneWithU(JSONObject.quote(U3)).getButtons();

        assertEquals(Arrays.asList("0", "1", "2"), ids(buttons));
        assertEquals(InboxButtonAction.COPY, buttons.get(0).getAction());
        assertEquals(InboxButtonAction.OPEN, buttons.get(1).getAction());
        assertEquals(InboxButtonAction.CUSTOM, buttons.get(2).getAction());
    }

    @Test
    public void messageWithoutButtons_hasEmptyList() throws Exception {
        assertTrue(loadOne("{}").getButtons().isEmpty());
        assertTrue(loadOneRaw("").getButtons().isEmpty());
    }

    @Test
    public void oldButtons_areNotInTheList() throws Exception {
        String old =
                buttonsU("{\"title\":\"Site\",\"url\":\"https://a.b\"}", "{\"title\":\"X\",\"action\":\"dismiss\"}");
        String actionParams = "{\"u\":" + old + "}";

        assertTrue(loadOne(actionParams).getButtons().isEmpty());
        assertFalse(InboxButtonParser.hasServerButtons(actionParams));
    }

    @Test
    public void unexecutableButtons_areDropped_othersKeepIds() throws Exception {
        String u = buttonsU(
                "{\"id\":\"0\",\"title\":\"   \",\"action\":\"open\",\"url\":\"https://a.b\"}",
                "{\"id\":\"1\",\"title\":\"Ok\",\"action\":\"copy\"}",
                "{\"id\":\"2\",\"title\":\"Go\",\"action\":\"open\",\"url\":\"https://a.b\"}");

        assertEquals(Arrays.asList("2"), ids(loadOneWithU(u).getButtons()));
    }

    @Test
    public void unicodeWhitespaceTitle_isDropped() throws Exception {
        String u = buttonsU(
                "{\"id\":\"0\",\"title\":\"\u00A0\u3000\",\"action\":\"open\",\"url\":\"https://a.b\"}",
                "{\"id\":\"1\",\"title\":\"\u2028\u0085\\t\",\"action\":\"open\",\"url\":\"https://a.b\"}",
                "{\"id\":\"2\",\"title\":\"\u00A0Go\u00A0\",\"action\":\"open\",\"url\":\"https://a.b\"}");

        List<InboxButton> buttons = loadOneWithU(u).getButtons();

        assertEquals(Arrays.asList("2"), ids(buttons));
        assertEquals("\u00A0Go\u00A0", buttons.get(0).getTitle());
    }

    @Test
    public void unknownAction_openWithoutUrl_urlWithoutScheme_areDropped() throws Exception {
        String u = buttonsU(
                "{\"id\":\"0\",\"title\":\"A\",\"action\":\"share\"}",
                "{\"id\":\"1\",\"title\":\"B\",\"action\":\"open\"}",
                open("2", "example.com/x"));
        String actionParams = "{\"u\":" + u + "}";

        assertTrue(loadOne(actionParams).getButtons().isEmpty());
        assertTrue(InboxButtonParser.hasServerButtons(actionParams));
    }

    @Test
    public void openButton_blockedSchemeInAnyCase_isDropped() throws Exception {
        String[] blocked = {
            "javascript:alert(1)",
            "JavaScript:alert(1)",
            "data:text/html,x",
            "vbscript:x",
            "file:///sdcard/x",
            "INTENT:#Intent;end",
            "  javascript:x"
        };
        for (String url : blocked) {
            assertTrue(
                    url,
                    InboxButtonParser.parse("{\"u\":" + buttonsU(open("0", url)) + "}")
                            .isEmpty());
        }

        String u = buttonsU(open("0", "myapp://catalog"), open("1", "mailto:a@b.c"));
        assertEquals(Arrays.asList("0", "1"), ids(loadOneWithU(u).getButtons()));
    }

    @Test
    public void numericId_isNotAServerButton() throws Exception {
        String u = buttonsU("{\"id\":0,\"title\":\"A\",\"action\":\"open\",\"url\":\"https://a.b\"}");
        String actionParams = "{\"u\":" + u + "}";

        assertFalse(InboxButtonParser.hasServerButtons(actionParams));
        assertTrue(loadOne(actionParams).getButtons().isEmpty());
    }

    @Test
    public void mixedMessage_buttonWithoutIdIsDropped() throws Exception {
        String u = buttonsU(open("1", "https://a.b"), "{\"title\":\"Site\",\"url\":\"https://a.b\"}");

        assertEquals(Arrays.asList("1"), ids(loadOneWithU(u).getButtons()));
    }

    @Test
    public void openUrl_withSurroundingWhitespace_isStoredTrimmed() throws Exception {
        String u = buttonsU(open("0", "  https://a.b/x"));

        List<InboxButton> buttons = loadOneWithU(u).getButtons();

        assertEquals(1, buttons.size());
        assertEquals("https://a.b/x", buttons.get(0).getUrl());
    }

    @Test
    public void moreThanThree_capsAtThree() throws Exception {
        String u = buttonsU(
                open("0", "https://a.b/0"),
                open("1", "https://a.b/1"),
                open("2", "https://a.b/2"),
                open("0", "https://a.b/3"),
                open("1", "https://a.b/4"));

        List<InboxButton> buttons = loadOneWithU(u).getButtons();

        assertEquals(3, buttons.size());
        assertEquals("https://a.b/0", buttons.get(0).getUrl());
        assertEquals("https://a.b/1", buttons.get(1).getUrl());
        assertEquals("https://a.b/2", buttons.get(2).getUrl());
    }

    @Test
    public void colors_rgbaOrderAndInvalidFormats() throws Exception {
        assertEquals(Integer.valueOf(0x801A73E8), textColorOf("\"#1A73E880\""));
        assertEquals(Integer.valueOf(0xFFFFFFFF), textColorOf("\"#ffffff\""));
        for (String invalid : new String[] {"\"red\"", "\"#FFF\"", "\"#GGGGGG\"", "\"1A73E8\"", "123"}) {
            assertNull(invalid, textColorOf(invalid));
        }
    }

    private Integer textColorOf(String colorJson) {
        String button = "{\"id\":\"0\",\"title\":\"A\",\"action\":\"open\",\"url\":\"https://a.b\",\"text_color\":"
                + colorJson + "}";
        List<InboxButton> buttons = InboxButtonParser.parse("{\"u\":" + buttonsU(button) + "}");
        assertEquals(1, buttons.size());
        return buttons.get(0).getTextColor();
    }

    @Test
    public void customWithoutData_isKeptWithNullData() throws Exception {
        List<InboxButton> buttons = loadOneWithU(buttonsU("{\"id\":\"0\",\"title\":\"A\",\"action\":\"custom\"}"))
                .getButtons();

        assertEquals(1, buttons.size());
        assertEquals(InboxButtonAction.CUSTOM, buttons.get(0).getAction());
        assertNull(buttons.get(0).getData());
    }

    @Test
    public void malformedActionParams_noButtonsNoCrash() throws Exception {
        assertTrue(InboxButtonParser.parse("{not json").isEmpty());
        assertFalse(InboxButtonParser.hasServerButtons("{not json"));
        assertTrue(loadOne("{\"u\":\"not json\"}").getButtons().isEmpty());
        assertFalse(InboxButtonParser.hasServerButtons("{\"u\":\"not json\"}"));
    }

    @Test
    public void pushMessage_buttonsFromStringU() {
        Bundle bundle = new Bundle();
        bundle.putString("pw_inbox", "m1");
        bundle.putString("title", "Hello");
        bundle.putString("p", "h1");
        bundle.putString("inbox_params", "{}");
        bundle.putString("u", U3);

        InboxMessageInternal internal =
                new InboxMessageInternal.Builder().setPushBundle(bundle).build();

        assertEquals(Arrays.asList("0", "1", "2"), ids(new InboxMessageImpl(internal).getButtons()));
    }

    @Test
    public void serializedMessage_keepsButtons() throws Exception {
        InboxMessage message = loadOneWithU(U3);
        assertEquals(3, message.getButtons().size());

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(message);
        }
        InboxMessage restored;
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            restored = (InboxMessage) in.readObject();
        }

        assertNotNull(restored);
        assertEquals(Arrays.asList("0", "1", "2"), ids(restored.getButtons()));
        assertEquals(InboxButtonAction.COPY, restored.getButtons().get(0).getAction());
    }
}
