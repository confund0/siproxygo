package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.siproxygo.entities.Room;
import com.siproxygo.xmpp.Jid;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ChannelDiscoveryTest {

    private static String info(final String name, final String description, final int users) {
        return "{\"identities\":[{\"category\":\"conference\",\"type\":\"text\",\"name\":\""
                + name
                + "\"}],\"features\":[\"http://jabber.org/protocol/muc\"],\"forms\":[{\"type\":"
                + "\"http://jabber.org/protocol/muc#roominfo\",\"fields\":{"
                + "\"muc#roominfo_description\":[\""
                + description
                + "\"],\"muc#roominfo_lang\":[\"de\"],\"muc#roominfo_occupants\":[\""
                + users
                + "\"]}}]}";
    }

    private static void result(final Rig rig, final int index, final String op, final String value)
            throws InterruptedException {
        rig.emit(
                "result", "{\"id\":\"req-" + index + "\",\"op\":\"" + op + "\",\"value\":" + value + "}");
    }

    @Test
    public void infoQueryGivesTheRoomFields() throws Exception {
        final Room room =
                Room.of(
                        Jid.of("tea@conference.example.org"),
                        RoomHandler.infoQuery(new JSONObject(info("Tea", "Hot drinks", 7))));
        assertEquals(Jid.of("tea@conference.example.org"), room.getRoom());
        assertEquals("Tea", room.getName());
        assertEquals("Hot drinks", room.getDescription());
        assertEquals("de", room.getLanguage());
        assertEquals(7, room.numberOfUsers);
    }

    @Test
    public void localSearchChainsTheThreeCalls() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        final AtomicReference<List<Room>> found = new AtomicReference<>();
        final int from = rig.glue().calls.size();
        rig.service.discoverChannels("", found::set);
        rig.drain();
        assertEquals(List.of("roomServices"), rig.callsAfter(from));
        result(rig, from, "RoomServices", "[\"conference.example.org\"]");
        assertEquals(
                List.of("discoItems conference.example.org "), rig.callsAfter(from + 1));
        result(
                rig,
                from + 1,
                "DiscoItems",
                "[{\"jid\":\"a@conference.example.org\",\"name\":\"A\"},"
                        + "{\"jid\":\"b@conference.example.org\"},"
                        + "{\"jid\":\"gone@conference.example.org\"},{\"node\":\"x\"}]");
        assertEquals(
                List.of(
                        "discoInfo a@conference.example.org ",
                        "discoInfo b@conference.example.org ",
                        "discoInfo gone@conference.example.org "),
                rig.callsAfter(from + 2));
        result(rig, from + 2, "DiscoInfo", info("Few", "few users", 2));
        result(rig, from + 3, "DiscoInfo", info("Many", "many users", 5));
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + (from + 4)
                        + "\",\"op\":\"DiscoInfo\",\"error\":{\"code\":\"stanza\","
                        + "\"condition\":\"item-not-found\",\"text\":\"gone\"}}");
        final List<Room> rooms = found.get();
        assertNotNull(rooms);
        assertEquals(2, rooms.size());
        assertEquals("Many", rooms.get(0).getName());
        assertEquals(Jid.of("b@conference.example.org"), rooms.get(0).getRoom());
        assertEquals("Few", rooms.get(1).getName());
        assertTrue(Rig.log().contains("channel_disco_failed"));
    }

    @Test
    public void firstSearchGivesOnlyMatchingRooms() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        final AtomicReference<List<Room>> found = new AtomicReference<>();
        final int from = rig.glue().calls.size();
        rig.service.discoverChannels("Tea", found::set);
        rig.drain();
        result(rig, from, "RoomServices", "[\"conference.example.org\"]");
        result(
                rig,
                from + 1,
                "DiscoItems",
                "[{\"jid\":\"tea@conference.example.org\"},"
                        + "{\"jid\":\"cafe@conference.example.org\"}]");
        result(rig, from + 2, "DiscoInfo", info("tea time", "hot drinks", 2));
        result(rig, from + 3, "DiscoInfo", info("Cafe", "coffee", 5));
        final List<Room> rooms = found.get();
        assertNotNull(rooms);
        assertEquals(1, rooms.size());
        assertEquals("tea time", rooms.get(0).getName());
    }

    @Test
    public void noServicesGivesAnEmptyList() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        final AtomicReference<List<Room>> found = new AtomicReference<>();
        final int from = rig.glue().calls.size();
        rig.service.discoverChannels("", found::set);
        rig.drain();
        result(rig, from, "RoomServices", "[]");
        assertEquals(List.of("roomServices"), rig.callsAfter(from));
        assertEquals(List.of(), found.get());
    }
}
