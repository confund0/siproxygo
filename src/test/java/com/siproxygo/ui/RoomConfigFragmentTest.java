package com.siproxygo.ui;

import static org.junit.Assert.assertEquals;

import com.siproxygo.bisat.RoomForm;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public class RoomConfigFragmentTest {

    private static RoomForm.Field field(final String var, final String type, final String... values) {
        return new RoomForm.Field(var, type, "", List.of(values), List.of(), false);
    }

    private static final RoomForm FORM =
            new RoomForm(
                    List.of(
                            field("FORM_TYPE", "hidden", "http://jabber.org/protocol/muc#roomconfig"),
                            field(RoomDraft.NAME, "text-single", "Room"),
                            field("muc#roomconfig_persistentroom", "boolean", "true"),
                            field("muc#roomconfig_moderatedroom", "boolean", "0"),
                            field("muc#roomconfig_maxusers", "list-single", "20"),
                            field("muc#roomconfig_roomadmins", "jid-multi", "a@x", "b@x"),
                            new RoomForm.Field(
                                    "muc#roomconfig_presencebroadcast",
                                    "list-multi",
                                    "",
                                    List.of("participant", "moderator"),
                                    List.of(
                                            new RoomForm.Option("Moderator", "moderator"),
                                            new RoomForm.Option("Participant", "participant")),
                                    false),
                            field("", "fixed", "Some text")));

    @Test
    public void draftValuesSkipNameHiddenFixedAndNormalize() {
        final Map<String, String> values = RoomConfigFragment.draftValues(FORM);
        assertEquals(
                List.of(
                        "muc#roomconfig_persistentroom",
                        "muc#roomconfig_moderatedroom",
                        "muc#roomconfig_maxusers",
                        "muc#roomconfig_roomadmins",
                        "muc#roomconfig_presencebroadcast"),
                List.copyOf(values.keySet()));
        assertEquals("1", values.get("muc#roomconfig_persistentroom"));
        assertEquals("0", values.get("muc#roomconfig_moderatedroom"));
        assertEquals("20", values.get("muc#roomconfig_maxusers"));
        assertEquals("a@x\nb@x", values.get("muc#roomconfig_roomadmins"));
        assertEquals("moderator\nparticipant", values.get("muc#roomconfig_presencebroadcast"));
    }

    @Test
    public void pushValuesTurnMultiFieldsIntoLines() {
        final Map<String, Object> changed = new LinkedHashMap<>();
        changed.put("muc#roomconfig_roomadmins", "a@x\n\n  c@x \n");
        changed.put("muc#roomconfig_presencebroadcast", "");
        changed.put("muc#roomconfig_maxusers", "30");
        changed.put("muc#roomconfig_moderatedroom", "1");
        final Map<String, Object> out = RoomConfigFragment.pushValues(FORM, changed);
        assertEquals(List.of("a@x", "c@x"), out.get("muc#roomconfig_roomadmins"));
        assertEquals(List.of(), out.get("muc#roomconfig_presencebroadcast"));
        assertEquals("30", out.get("muc#roomconfig_maxusers"));
        assertEquals("1", out.get("muc#roomconfig_moderatedroom"));
    }
}
