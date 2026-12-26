package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class RoomFormTest {

    private static final String FORM =
            "{\"fields\":["
                    + "{\"var\":\"muc#roomconfig_persistentroom\",\"type\":\"boolean\","
                    + "\"label\":\"Persistent\",\"values\":[\"1\"],\"required\":true},"
                    + "{\"var\":\"muc#roomconfig_roomname\",\"type\":\"text-single\","
                    + "\"label\":\"Name\",\"values\":[\"Coven\"]},"
                    + "{\"var\":\"muc#roomconfig_whois\",\"type\":\"list-single\","
                    + "\"label\":\"Who\",\"values\":[\"moderators\"],\"options\":["
                    + "{\"label\":\"Moderators\",\"value\":\"moderators\"},"
                    + "{\"value\":\"anyone\"}]},"
                    + "{\"var\":\"muc#roomconfig_roomadmins\",\"type\":\"jid-multi\","
                    + "\"values\":[\"bob@example.org\",\"carol@example.org\"]},"
                    + "{\"var\":\"muc#roomconfig_roomdesc\",\"type\":\"text-single\","
                    + "\"media\":[{\"type\":\"image/png\",\"uri\":\"cid:x\"}],\"extra\":1}"
                    + "],\"other\":true}";

    @Test
    public void parseReadsEveryFieldKind() throws Exception {
        final List<RoomForm.Field> fields = RoomForm.parse(FORM).fields();
        assertEquals(5, fields.size());

        final var persistent = fields.get(0);
        assertEquals("muc#roomconfig_persistentroom", persistent.var());
        assertEquals("boolean", persistent.type());
        assertEquals("Persistent", persistent.label());
        assertEquals(List.of("1"), persistent.values());
        assertTrue(persistent.required());

        final var name = fields.get(1);
        assertEquals("text-single", name.type());
        assertEquals(List.of("Coven"), name.values());
        assertFalse(name.required());
        assertEquals(List.of(), name.options());

        final var whois = fields.get(2);
        assertEquals("list-single", whois.type());
        assertEquals(List.of("moderators"), whois.values());
        assertEquals(
                List.of(
                        new RoomForm.Option("Moderators", "moderators"),
                        new RoomForm.Option("", "anyone")),
                whois.options());

        final var admins = fields.get(3);
        assertEquals("jid-multi", admins.type());
        assertEquals("", admins.label());
        assertEquals(List.of("bob@example.org", "carol@example.org"), admins.values());

        final var desc = fields.get(4);
        assertEquals("muc#roomconfig_roomdesc", desc.var());
        assertEquals(List.of(), desc.values());
        assertEquals(List.of(), desc.options());
    }

    @Test
    public void parseWithoutFieldsIsEmpty() throws Exception {
        assertEquals(List.of(), RoomForm.parse("{}").fields());
    }
}
