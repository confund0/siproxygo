package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.siproxygo.entities.Room;
import com.siproxygo.services.ChannelDiscoveryService;
import com.siproxygo.xmpp.Jid;
import java.util.List;
import java.util.Set;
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

    private static final class Found
            implements ChannelDiscoveryService.OnChannelSearchResultsFound {
        List<Room> rooms;
        long retryAfterMs = -1;

        @Override
        public void onChannelSearchResultsFound(final List<Room> results) {
            rooms = results;
        }

        @Override
        public void onRateLimited(final long retryAfterMs) {
            this.retryAfterMs = retryAfterMs;
        }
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
        rig.service.discoverChannels(
                "", ChannelDiscoveryService.Method.LOCAL, Set.of(), found::set);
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
    public void localSearchAsksInfoOfTheFirst100RoomsOnly() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        final int from = rig.glue().calls.size();
        rig.service.discoverChannels(
                "", ChannelDiscoveryService.Method.LOCAL, Set.of(), rooms -> {});
        rig.drain();
        result(rig, from, "RoomServices", "[\"conference.example.org\"]");
        final StringBuilder items = new StringBuilder("[");
        for (int i = 0; i < 150; i++) {
            items.append(i == 0 ? "" : ",").append("{\"jid\":\"r").append(i);
            items.append("@conference.example.org\"}");
        }
        result(rig, from + 1, "DiscoItems", items.append("]").toString());
        final List<String> calls = rig.callsAfter(from + 2);
        assertEquals(100, calls.size());
        assertEquals("discoInfo r99@conference.example.org ", calls.get(99));
    }

    @Test
    public void firstSearchGivesOnlyMatchingRooms() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        final AtomicReference<List<Room>> found = new AtomicReference<>();
        final int from = rig.glue().calls.size();
        rig.service.discoverChannels(
                "Tea", ChannelDiscoveryService.Method.LOCAL, Set.of(), found::set);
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
        rig.service.discoverChannels(
                "", ChannelDiscoveryService.Method.LOCAL, Set.of(), found::set);
        rig.drain();
        result(rig, from, "RoomServices", "[]");
        assertEquals(List.of("roomServices"), rig.callsAfter(from));
        assertEquals(List.of(), found.get());
    }

    @Test
    public void searchMapsTheChannelsInServiceOrder() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        final Found found = new Found();
        final int from = rig.glue().calls.size();
        rig.service.discoverChannels(
                "emacs", ChannelDiscoveryService.Method.SEARCH, Set.of(), found);
        rig.drain();
        assertEquals(
                List.of(SEARCH + "{\"text\":\"emacs\",\"max\":100}"), rig.callsAfter(from));
        result(
                rig,
                from,
                "SearchChannels",
                "{\"channels\":[{\"address\":\"alpha@muc.example.com\",\"name\":\"Alpha\","
                        + "\"description\":\"\",\"language\":\"\",\"users\":-1,"
                        + "\"serviceType\":\"\",\"open\":false},"
                        + "{\"address\":\"mix@mix.example.com\",\"name\":\"Mix\","
                        + "\"serviceType\":\"xep-0369\",\"open\":true},"
                        + "{\"address\":\"zed@conference.example.net\",\"name\":\"Zed\","
                        + "\"description\":\"emacs talk\",\"language\":\"en\",\"users\":12,"
                        + "\"serviceType\":\"xep-0045\",\"open\":true,\"anonymity\":\"semi\"}],"
                        + "\"first\":\"alpha\",\"last\":\"zed\",\"total\":-1}");
        assertEquals(1, rig.callsAfter(from).size());
        assertNotNull(found.rooms);
        assertEquals(2, found.rooms.size());
        final Room alpha = found.rooms.get(0);
        assertEquals(Jid.of("alpha@muc.example.com"), alpha.getRoom());
        assertEquals("Alpha", alpha.getName());
        assertEquals(-1, alpha.numberOfUsers);
        assertTrue(alpha.membersOnly);
        final Room zed = found.rooms.get(1);
        assertEquals(Jid.of("zed@conference.example.net"), zed.getRoom());
        assertEquals("Zed", zed.getName());
        assertEquals("emacs talk", zed.getDescription());
        assertEquals("en", zed.language);
        assertEquals(12, zed.numberOfUsers);
        assertFalse(zed.membersOnly);
        assertEquals(-1, found.retryAfterMs);
    }

    private static final String SEARCH = "searchChannels api@search.jabber.network ";

    @Test
    public void serverSearchAsksPerServerByAddress() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        final Found found = new Found();
        final int from = rig.glue().calls.size();
        rig.service.discoverChannels(
                "",
                ChannelDiscoveryService.Method.SEARCH,
                Set.of("example.org", "example.net"),
                found);
        rig.drain();
        final String flags = ",\"noName\":true,\"noDescription\":true,\"max\":100}";
        assertEquals(
                List.of(SEARCH + "{\"text\":\"example.net\"" + flags), rig.callsAfter(from));
        result(
                rig,
                from,
                "SearchChannels",
                "{\"channels\":[{\"address\":\"a@conference.example.net\"},"
                        + "{\"address\":\"b@example.net.other.com\"}],\"total\":-1}");
        assertNull(found.rooms);
        assertEquals(
                List.of(SEARCH + "{\"text\":\"example.org\"" + flags), rig.callsAfter(from + 1));
        result(
                rig,
                from + 1,
                "SearchChannels",
                "{\"channels\":[{\"address\":\"c@muc.example.org\"}],\"total\":-1}");
        assertEquals(2, rig.callsAfter(from).size());
        assertEquals(2, found.rooms.size());
        assertEquals(Jid.of("a@conference.example.net"), found.rooms.get(0).getRoom());
        assertEquals(Jid.of("c@muc.example.org"), found.rooms.get(1).getRoom());
    }

    @Test
    public void localRoomFlagsComeFromTheFeatures() throws Exception {
        final Room plain =
                Room.of(
                        Jid.of("tea@conference.example.org"),
                        RoomHandler.infoQuery(new JSONObject(info("Tea", "Hot drinks", 7))));
        assertFalse(plain.membersOnly);
        final Room closed =
                Room.of(
                        Jid.of("club@conference.example.org"),
                        RoomHandler.infoQuery(
                                new JSONObject(
                                        "{\"features\":[\"http://jabber.org/protocol/muc\","
                                                + "\"muc_membersonly\"]}")));
        assertTrue(closed.membersOnly);
    }

    @Test
    public void emptySearchAsksForAllAndAnErrorGivesAnEmptyList() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        final Found found = new Found();
        final int from = rig.glue().calls.size();
        rig.service.discoverChannels("", ChannelDiscoveryService.Method.SEARCH, Set.of(), found);
        rig.drain();
        assertEquals(
                List.of("searchChannels api@search.jabber.network {\"all\":true,\"max\":100}"),
                rig.callsAfter(from));
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"SearchChannels\",\"error\":{\"code\":\"timeout\","
                        + "\"text\":\"no answer\"}}");
        assertEquals(List.of(), found.rooms);
        assertEquals(-1, found.retryAfterMs);
        assertTrue(Rig.log().contains("channel_search_failed"));
    }

    @Test
    public void rateLimitedGivesTheWaitAndAnEmptyList() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        final Found found = new Found();
        final int from = rig.glue().calls.size();
        rig.service.discoverChannels("tea", ChannelDiscoveryService.Method.SEARCH, Set.of(), found);
        rig.drain();
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"SearchChannels\",\"error\":{\"code\":\"rateLimited\","
                        + "\"condition\":\"resource-constraint\",\"text\":\"slow down\","
                        + "\"retryAfterMs\":30000}}");
        assertEquals(List.of(), found.rooms);
        assertEquals(30000, found.retryAfterMs);
    }
}
