package com.siproxygo.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

public class RoomDraftTest {

    private static final int BASIC = 0;
    private static final int CONFIG = 2;

    private static Map<String, String> basic(
            final String name, final String description, final String subject) {
        final Map<String, String> now = new HashMap<>();
        now.put(RoomDraft.NAME, name);
        now.put(RoomDraft.DESCRIPTION, description);
        now.put(RoomDraft.SUBJECT, subject);
        return now;
    }

    @Test
    public void trimLeavesAConfigValueAsTyped() {
        final RoomDraft draft = new RoomDraft();
        draft.follow(CONFIG, Map.of("muc#roomconfig_roomsecret", ""));
        draft.set("muc#roomconfig_roomsecret", " pw ");
        draft.trim();
        assertEquals(Map.of("muc#roomconfig_roomsecret", " pw "), draft.changedConfig());
    }

    @Test
    public void followKeepsAPendingEdit() {
        final RoomDraft draft = new RoomDraft();
        draft.follow(BASIC, basic("Room", "Desc", null));
        draft.set(RoomDraft.NAME, "New room");
        draft.follow(BASIC, basic("Room", "Other desc", "Hello"));
        assertEquals("New room", draft.text(RoomDraft.NAME));
        assertEquals("Other desc", draft.text(RoomDraft.DESCRIPTION));
        assertEquals("Hello", draft.text(RoomDraft.SUBJECT));
        assertTrue(draft.isChanged(BASIC));
        draft.follow(BASIC, basic("New room", "Other desc", "Hello"));
        assertFalse(draft.isChanged());
    }

    @Test
    public void undoIsPerTab() {
        final RoomDraft draft = new RoomDraft();
        draft.follow(BASIC, basic("Room", "", ""));
        draft.follow(CONFIG, Map.of("muc#roomconfig_maxusers", "20"));
        draft.set(RoomDraft.SUBJECT, "Topic");
        draft.set("muc#roomconfig_maxusers", "30");
        draft.undo(BASIC);
        assertFalse(draft.isChanged(BASIC));
        assertEquals("", draft.text(RoomDraft.SUBJECT));
        assertTrue(draft.isChanged(CONFIG));
        assertEquals("30", draft.text("muc#roomconfig_maxusers"));
    }

    @Test
    public void changedConfigHoldsOnlyChanges() {
        final RoomDraft draft = new RoomDraft();
        draft.follow(BASIC, basic("Room", "Desc", "Hi"));
        draft.follow(CONFIG, Map.of("muc#roomconfig_maxusers", "20"));
        assertTrue(draft.changedConfig().isEmpty());
        assertNull(draft.changedSubject());
        draft.set(RoomDraft.DESCRIPTION, " New desc ");
        draft.set(RoomDraft.SUBJECT, "Hi there");
        draft.set(RoomDraft.NAME, "Room ");
        draft.trim();
        assertEquals(Map.of(RoomDraft.DESCRIPTION, "New desc"), draft.changedConfig());
        assertEquals("Hi there", draft.changedSubject());
    }
}
