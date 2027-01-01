package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

import com.siproxygo.entities.Conversation;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.manager.BookmarkManager;
import com.siproxygo.android.model.Bookmark;
import com.siproxygo.android.model.DynamicTag;
import com.siproxygo.android.model.ImmutableBookmark;
import java.util.List;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class BookmarkTest {

    private static final Jid ROOM = Jid.of("room@conference.example.org");
    private static final Jid AUTO_ROOM = Jid.of("auto@conference.example.org");
    private static final String EXTENSIONS =
            "<sort xmlns=\"urn:example:sort\">3</sort><x xmlns='urn:y'>a &amp; b \\ é</x>";

    private Rig rig;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
    }

    private BookmarkManager bookmarks() {
        return rig.connection.getManager(BookmarkManager.class);
    }

    private void fetched(final String value) throws Exception {
        final int index = rig.glue().calls.lastIndexOf("bookmarks");
        assertFalse("bind path made no bookmarks call", index < 0);
        rig.emit(
                "result",
                "{\"id\":\"req-" + index + "\",\"op\":\"Bookmarks\",\"value\":" + value + "}");
    }

    private void fetchedRoom() throws Exception {
        final var room = new JSONObject();
        room.put("room", ROOM.toString());
        room.put("name", "Room");
        room.put("nick", "al");
        room.put("autojoin", false);
        room.put("groups", new org.json.JSONArray(List.of("Work", "Friends")));
        room.put("extensions", EXTENSIONS);
        final var auto = new JSONObject();
        auto.put("room", AUTO_ROOM.toString());
        auto.put("autojoin", true);
        fetched("[" + room + "," + auto + "]");
    }

    @Test
    public void bookmarksResultFillsMap() throws Exception {
        fetchedRoom();
        final Bookmark bookmark = bookmarks().getBookmark(ROOM);
        assertNotNull(bookmark);
        assertEquals("Room", bookmark.getName());
        assertEquals("al", bookmark.getNick());
        assertFalse(bookmark.isAutoJoin());
        assertEquals(List.of("Work", "Friends"), bookmark.getGroups());
        assertEquals(EXTENSIONS, bookmark.getExtensions());
        assertEquals(DynamicTag.RosterGroup.of(List.of("Work", "Friends")), bookmark.getTags());
        assertEquals(2, bookmarks().getBookmarks().size());
        assertNotNull(rig.service.find(rig.account, AUTO_ROOM));
    }

    @Test
    public void bookmarkGoneOnRefetchArchivesConversation() throws Exception {
        fetchedRoom();
        final var conversation = rig.service.find(rig.account, AUTO_ROOM);
        assertEquals(Conversation.STATUS_AVAILABLE, conversation.getStatus());
        bookmarks().request();
        rig.drain();
        fetched("[{\"room\":\"" + ROOM + "\",\"autojoin\":false}]");
        assertEquals(Conversation.STATUS_ARCHIVED, conversation.getStatus());
        assertEquals(null, bookmarks().getBookmark(AUTO_ROOM));
    }

    @Test
    public void bookmarksErrorKeepsMap() throws Exception {
        final var kept =
                ImmutableBookmark.builder()
                        .account(rig.account)
                        .address(ROOM)
                        .isAutoJoin(false)
                        .build();
        bookmarks().putBookmark(kept);
        final int index = rig.glue().calls.indexOf("bookmarks");
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + index
                        + "\",\"op\":\"Bookmarks\",\"error\":{\"code\":\"net\",\"text\":\"x\"}}");
        assertEquals(kept, bookmarks().getBookmark(ROOM));
    }

    @Test
    public void createSendsGroupsAndExtensionsUnchanged() throws Exception {
        fetchedRoom();
        final int from = rig.glue().calls.size();
        final var modified =
                ImmutableBookmark.builder()
                        .from(bookmarks().getBookmark(ROOM))
                        .isAutoJoin(true)
                        .build();
        bookmarks().create(modified);
        rig.drain();
        final List<String> calls = rig.callsAfter(from);
        assertEquals(1, calls.size());
        final String call = calls.get(0);
        assertEquals("setBookmark ", call.substring(0, "setBookmark ".length()));
        final var json = new JSONObject(call.substring("setBookmark ".length()));
        assertEquals(ROOM.toString(), json.getString("room"));
        assertEquals("Room", json.getString("name"));
        assertEquals("al", json.getString("nick"));
        assertEquals(true, json.getBoolean("autojoin"));
        assertEquals("[\"Work\",\"Friends\"]", json.getJSONArray("groups").toString());
        assertEquals(EXTENSIONS, json.getString("extensions"));
        assertEquals(modified, bookmarks().getBookmark(ROOM));
    }

    @Test
    public void deleteSendsBareRoom() throws Exception {
        fetchedRoom();
        final int from = rig.glue().calls.size();
        bookmarks().delete(bookmarks().getBookmark(ROOM));
        rig.drain();
        assertEquals(List.of("removeBookmark " + ROOM), rig.callsAfter(from));
        assertEquals(null, bookmarks().getBookmark(ROOM));
    }

    private void pushed(final JSONObject bookmark, final boolean removed, final boolean all)
            throws Exception {
        final var event = new JSONObject();
        event.put("bookmark", bookmark);
        event.put("removed", removed);
        event.put("all", all);
        rig.emit("bookmark", event.toString());
    }

    @Test
    public void autojoinBookmarkEventJoinsRoom() throws Exception {
        final int from = rig.glue().calls.size();
        final var auto = new JSONObject();
        auto.put("room", AUTO_ROOM.toString());
        auto.put("nick", "al");
        auto.put("autojoin", true);
        pushed(auto, false, false);
        final Bookmark bookmark = bookmarks().getBookmark(AUTO_ROOM);
        assertNotNull(bookmark);
        assertEquals("al", bookmark.getNick());
        final var conversation = rig.service.find(rig.account, AUTO_ROOM);
        assertNotNull(conversation);
        assertEquals(Conversation.MODE_MULTI, conversation.getMode());
        final var joins =
                rig.callsAfter(from).stream().filter(c -> c.startsWith("joinRoom ")).toList();
        assertEquals(1, joins.size());
        final String[] call = joins.get(0).split(" ", 4);
        assertEquals(AUTO_ROOM.toString(), call[1]);
        assertEquals("al", call[2]);
    }

    @Test
    public void removedBookmarkEventArchivesConversation() throws Exception {
        fetchedRoom();
        final var conversation = rig.service.find(rig.account, AUTO_ROOM);
        assertEquals(Conversation.STATUS_AVAILABLE, conversation.getStatus());
        final var gone = new JSONObject();
        gone.put("room", AUTO_ROOM.toString());
        pushed(gone, true, false);
        assertEquals(Conversation.STATUS_ARCHIVED, conversation.getStatus());
        assertEquals(null, bookmarks().getBookmark(AUTO_ROOM));
        assertNotNull(bookmarks().getBookmark(ROOM));
    }

    @Test
    public void fullJidRoomDroppedFromFetch() throws Exception {
        fetched("[{\"room\":\"x@y/res\",\"autojoin\":false}]");
        assertEquals(null, bookmarks().getBookmark(Jid.of("x@y")));
        assertEquals(0, bookmarks().getBookmarks().size());
    }

    @Test
    public void fullJidRoomDroppedFromPush() throws Exception {
        final var bad = new JSONObject();
        bad.put("room", "x@y/res");
        bad.put("autojoin", false);
        pushed(bad, false, false);
        assertEquals(null, bookmarks().getBookmark(Jid.of("x@y")));
        assertEquals(0, bookmarks().getBookmarks().size());
    }

    @Test
    public void allBookmarksEventArchivesEveryOne() throws Exception {
        fetched(
                "[{\"room\":\""
                        + ROOM
                        + "\",\"autojoin\":true},{\"room\":\""
                        + AUTO_ROOM
                        + "\",\"autojoin\":true}]");
        final var room = rig.service.find(rig.account, ROOM);
        final var auto = rig.service.find(rig.account, AUTO_ROOM);
        assertEquals(Conversation.STATUS_AVAILABLE, room.getStatus());
        assertEquals(Conversation.STATUS_AVAILABLE, auto.getStatus());
        pushed(new JSONObject().put("room", ""), false, true);
        assertEquals(Conversation.STATUS_ARCHIVED, room.getStatus());
        assertEquals(Conversation.STATUS_ARCHIVED, auto.getStatus());
        assertEquals(0, bookmarks().getBookmarks().size());
    }
}
