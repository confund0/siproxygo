package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import com.siproxygo.R;
import com.siproxygo.entities.Contact;
import com.siproxygo.entities.Conversation;
import com.siproxygo.persistance.FileBackend;
import com.siproxygo.ui.interfaces.OnAvatarPublication;
import com.siproxygo.xmpp.Jid;
import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AvatarTest {

    private static final Jid BOB = Jid.of("bob@example.org");
    private static final Jid CAROL = Jid.of("carol@example.org");
    private static final String HASH = "0123456789abcdef0123456789abcdef01234567";

    private Rig rig;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
    }

    private static String avatar(final Jid jid, final String hash, final boolean room) {
        return "{\"jid\":\""
                + jid
                + "\",\"hash\":\""
                + hash
                + "\""
                + (hash.isEmpty() ? "" : ",\"type\":\"image/png\"")
                + ",\"source\":\"pep\",\"room\":"
                + room
                + "}";
    }

    private File cache(final String hash) {
        return FileBackend.getAvatarFile(rig.app, hash);
    }

    private Contact contact(final Jid jid) {
        return rig.account.getRoster().getContact(jid);
    }

    private void ok(final int call) throws InterruptedException {
        rig.emit(
                "result",
                "{\"id\":\"req-" + call + "\",\"op\":\"FetchAvatar\",\"value\":{\"bytes\":3}}");
    }

    @Test
    public void notCachedFetchesThenSets() throws Exception {
        final int from = rig.glue().calls.size();
        rig.emit("avatar", avatar(BOB, HASH, false));
        assertEquals(
                List.of("fetchAvatar bob@example.org " + HASH + " " + cache(HASH).getAbsolutePath()),
                rig.callsAfter(from));
        assertTrue(cache(HASH).getParentFile().isDirectory());
        assertNull(contact(BOB).getAvatar());
        ok(from);
        assertEquals(HASH, contact(BOB).getAvatar());
    }

    @Test
    public void cachedSetsAtOnce() throws Exception {
        assertTrue(cache(HASH).getParentFile().mkdirs() || cache(HASH).getParentFile().isDirectory());
        assertTrue(cache(HASH).createNewFile());
        final int from = rig.glue().calls.size();
        rig.emit("avatar", avatar(BOB, HASH, false));
        assertEquals(List.of(), rig.callsAfter(from));
        assertEquals(HASH, contact(BOB).getAvatar());
    }

    @Test
    public void emptyHashClears() throws Exception {
        contact(BOB).setAvatar(HASH);
        final int from = rig.glue().calls.size();
        rig.emit("avatar", avatar(BOB, "", false));
        assertEquals(List.of(), rig.callsAfter(from));
        assertNull(contact(BOB).getAvatar());
    }

    @Test
    public void sameHashFetchesOnce() throws Exception {
        final int from = rig.glue().calls.size();
        rig.emit("avatar", avatar(BOB, HASH, false));
        rig.emit("avatar", avatar(CAROL, HASH, false));
        assertEquals(1, rig.callsAfter(from).size());
        ok(from);
        assertEquals(HASH, contact(BOB).getAvatar());
        assertEquals(HASH, contact(CAROL).getAvatar());
    }

    @Test
    public void fetchErrorChangesNothing() throws Exception {
        contact(BOB).setAvatar("old");
        final int from = rig.glue().calls.size();
        rig.emit("avatar", avatar(BOB, HASH, false));
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"FetchAvatar\",\"error\":{\"code\":\"notFound\","
                        + "\"condition\":\"item-not-found\",\"text\":\"\"}}");
        assertEquals("old", contact(BOB).getAvatar());
        rig.emit("avatar", avatar(BOB, HASH, false));
        assertEquals(2, rig.callsAfter(from).size());
    }

    @Test
    public void ownBareJidSetsAccountAvatar() throws Exception {
        final int from = rig.glue().calls.size();
        rig.emit("avatar", avatar(Jid.of("alice@example.org"), HASH, false));
        ok(from);
        assertEquals(HASH, rig.account.getAvatar());
    }

    @Test
    public void occupantSetsUserAvatar() throws Exception {
        final Jid room = Jid.of("room@conference.example.org");
        final Conversation conversation =
                rig.service.findOrCreateConversation(rig.account, room, true, false);
        rig.emit(
                "roomJoined",
                "{\"room\":\"room@conference.example.org\",\"nick\":\"alice\",\"codes\":[110],"
                        + "\"rejoin\":false,\"occupant\":{\"nick\":\"alice\","
                        + "\"jid\":\"alice@example.org/SiproxyGo.abcd\",\"affiliation\":\"member\","
                        + "\"role\":\"participant\",\"show\":\"\",\"status\":\"\",\"self\":true,"
                        + "\"occupantId\":\"oid-a\"}}");
        rig.emit(
                "occupant",
                "{\"room\":\"room@conference.example.org\",\"occupant\":{\"nick\":\"bob\","
                        + "\"jid\":\"\",\"affiliation\":\"none\",\"role\":\"participant\","
                        + "\"show\":\"\",\"status\":\"\",\"self\":false},\"available\":true,"
                        + "\"newNick\":\"\",\"codes\":[]}");
        final Jid bob = Jid.of("room@conference.example.org/bob");
        final int from = rig.glue().calls.size();
        rig.emit("avatar", avatar(bob, HASH, true));
        assertEquals(
                List.of(
                        "fetchAvatar room@conference.example.org/bob "
                                + HASH
                                + " "
                                + cache(HASH).getAbsolutePath()),
                rig.callsAfter(from));
        ok(from);
        assertEquals(HASH, conversation.getMucOptions().getUser(bob).getAvatar());

        rig.emit("avatar", avatar(bob, "", true));
        assertNull(conversation.getMucOptions().getUser(bob).getAvatar());
    }

    private static final class Publication implements OnAvatarPublication {
        volatile String outcome;

        @Override
        public void onAvatarPublicationSucceeded() {
            outcome = "ok";
        }

        @Override
        public void onAvatarPublicationFailed(final int res) {
            outcome = "failed " + res;
        }
    }

    private Uri pickImage() throws Exception {
        final File image = new File(rig.app.getCacheDir(), "pick.png");
        final Bitmap bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.RED);
        try (final var out = new FileOutputStream(image)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        }
        return Uri.fromFile(image);
    }

    private int publish(final Publication callback, final boolean open) throws Exception {
        final Uri image = pickImage();
        final int from = rig.glue().calls.size();
        rig.service.publishAvatar(rig.account, image, open, callback);
        Rig.waitFor(() -> rig.glue().calls.size() > from);
        rig.drain();
        return from;
    }

    private static final Jid ROOM = Jid.of("room@conference.example.org");

    private Conversation room() throws InterruptedException {
        final Conversation conversation =
                rig.service.findOrCreateConversation(rig.account, ROOM, true, false);
        rig.drain();
        return conversation;
    }

    private int publishRoom(final Conversation conversation, final Publication callback)
            throws Exception {
        final Uri image = pickImage();
        final int from = rig.glue().calls.size();
        rig.service.publishMucAvatar(conversation, image, callback);
        Rig.waitFor(() -> rig.glue().calls.size() > from);
        rig.drain();
        return from;
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void roomPublishSendsThumbnailThenSetsRoomContact() throws Exception {
        final Conversation conversation = room();
        final var callback = new Publication();
        final int from = publishRoom(conversation, callback);
        final List<String> calls = rig.callsAfter(from);
        assertEquals(1, calls.size());
        final String path = calls.get(0).split(" ")[2];
        assertEquals("setRoomAvatar " + ROOM + " " + path + " image/jpeg", calls.get(0));
        assertEquals(cache(new File(path).getName()).getAbsolutePath(), path);
        assertNull(contact(ROOM).getAvatar());
        assertNull(callback.outcome);

        result(from, "SetRoomAvatar", ",\"value\":{\"hash\":\"" + HASH + "\"}");
        assertEquals(HASH, contact(ROOM).getAvatar());
        assertEquals(HASH, conversation.getMucOptions().getAvatar());
        assertEquals("ok", callback.outcome);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void roomPublishForbiddenIsOwnerOnly() throws Exception {
        final Conversation conversation = room();
        contact(ROOM).setAvatar("old");
        final var callback = new Publication();
        final int from = publishRoom(conversation, callback);
        result(
                from,
                "SetRoomAvatar",
                ",\"error\":{\"code\":\"stanza\",\"condition\":\"forbidden\",\"text\":\"\"}");
        assertEquals("old", contact(ROOM).getAvatar());
        assertEquals(
                "failed " + R.string.only_the_owner_can_change_group_chat_avatar,
                callback.outcome);
    }

    @Test
    public void roomDeleteClearsRoomContact() throws Exception {
        final Conversation conversation = room();
        contact(ROOM).setAvatar(HASH);
        final var callback = new Publication();
        final int from = rig.glue().calls.size();
        rig.service.deleteMucAvatar(conversation, callback);
        rig.drain();
        assertEquals(List.of("deleteRoomAvatar " + ROOM), rig.callsAfter(from));
        assertEquals(HASH, contact(ROOM).getAvatar());

        result(from, "DeleteRoomAvatar", ",\"value\":null");
        assertNull(contact(ROOM).getAvatar());
        assertEquals("ok", callback.outcome);
    }

    @Test
    public void roomDeleteErrorKeepsAvatar() throws Exception {
        final Conversation conversation = room();
        contact(ROOM).setAvatar(HASH);
        final var callback = new Publication();
        final int from = rig.glue().calls.size();
        rig.service.deleteMucAvatar(conversation, callback);
        rig.drain();
        result(
                from,
                "DeleteRoomAvatar",
                ",\"error\":{\"code\":\"notConnected\",\"condition\":\"\",\"text\":\"\"}");
        assertEquals(HASH, contact(ROOM).getAvatar());
        assertEquals("failed " + R.string.error_publish_avatar_server_reject, callback.outcome);
    }

    @Test
    public void roomOwnAvatarEventSetsRoomContact() throws Exception {
        final Conversation conversation = room();
        final int from = rig.glue().calls.size();
        rig.emit("avatar", avatar(ROOM, HASH, true));
        assertEquals(
                List.of("fetchAvatar " + ROOM + " " + HASH + " " + cache(HASH).getAbsolutePath()),
                rig.callsAfter(from));
        ok(from);
        assertEquals(HASH, contact(ROOM).getAvatar());
        assertEquals(HASH, conversation.getMucOptions().getAvatar());

        rig.emit("avatar", avatar(ROOM, "", true));
        assertNull(contact(ROOM).getAvatar());
    }

    private void result(final int call, final String op, final String rest)
            throws InterruptedException {
        rig.emit("result", "{\"id\":\"req-" + call + "\",\"op\":\"" + op + "\"" + rest + "}");
    }

    private static final String ERROR =
            ",\"error\":{\"code\":\"forbidden\",\"condition\":\"forbidden\",\"text\":\"\"}";

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void publishSendsThumbnailThenSetsHash() throws Exception {
        final var callback = new Publication();
        final int from = publish(callback, true);
        final List<String> calls = rig.callsAfter(from);
        assertEquals(1, calls.size());
        final String path = calls.get(0).split(" ")[1];
        assertEquals("publishAvatar " + path + " image/jpeg 64x64 true", calls.get(0));
        assertEquals(cache(new File(path).getName()).getAbsolutePath(), path);
        assertTrue(new File(path).isFile());
        assertNull(rig.account.getAvatar());
        assertNull(callback.outcome);

        result(from, "PublishAvatar", ",\"value\":{\"hash\":\"" + HASH + "\"}");
        assertEquals(HASH, rig.account.getAvatar());
        assertEquals(HASH, rig.saved().getAvatar());
        assertEquals("ok", callback.outcome);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void publishErrorKeepsOldAvatar() throws Exception {
        rig.account.setAvatar("old");
        final var callback = new Publication();
        final int from = publish(callback, false);
        assertTrue(rig.callsAfter(from).get(0).endsWith(" 64x64 false"));
        result(from, "PublishAvatar", ERROR);
        assertEquals("old", rig.account.getAvatar());
        assertEquals("failed " + R.string.error_publish_avatar_server_reject, callback.outcome);
    }

    @Test
    public void deleteClearsAvatar() throws Exception {
        rig.account.setAvatar(HASH);
        rig.service.databaseBackend.updateAccount(rig.account);
        final int from = rig.glue().calls.size();
        rig.service.deleteAvatar(rig.account);
        rig.drain();
        assertEquals(List.of("deleteAvatar"), rig.callsAfter(from));
        assertEquals(HASH, rig.account.getAvatar());

        result(from, "DeleteAvatar", "");
        assertNull(rig.account.getAvatar());
        assertNull(rig.saved().getAvatar());
    }

    @Test
    public void deleteErrorKeepsAvatar() throws Exception {
        rig.account.setAvatar(HASH);
        final int from = rig.glue().calls.size();
        rig.service.deleteAvatar(rig.account);
        rig.drain();
        result(from, "DeleteAvatar", ERROR);
        assertEquals(HASH, rig.account.getAvatar());
    }

    private boolean checkForAvatar(final String rest) throws Exception {
        final int from = rig.glue().calls.size();
        final var future = rig.service.checkForAvatar(rig.account);
        rig.drain();
        assertEquals(List.of("avatarMetadata alice@example.org"), rig.callsAfter(from));
        assertFalse(future.isDone());
        result(from, "AvatarMetadata", rest);
        return future.get(5, TimeUnit.SECONDS);
    }

    @Test
    public void checkForAvatarEmptyHashIsFalse() throws Exception {
        assertFalse(checkForAvatar(",\"value\":" + avatar(Jid.of("alice@example.org"), "", false)));
    }

    @Test
    public void checkForAvatarHashIsTrue() throws Exception {
        assertTrue(checkForAvatar(",\"value\":" + avatar(Jid.of("alice@example.org"), HASH, false)));
    }

    @Test
    public void checkForAvatarErrorSkipsSetupScreen() throws Exception {
        assertTrue(checkForAvatar(ERROR));
    }
}
