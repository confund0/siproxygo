package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;

import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.xmpp.Jid;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class RoomPmSendTest {

    private static final String ROOM_TEXT = "room@conference.example.org";

    private Rig rig;
    private Conversation conversation;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        conversation =
                rig.service.findOrCreateConversation(
                        rig.account, Jid.of(ROOM_TEXT), true, false);
    }

    private Message sendToRoom(final Message message) throws Exception {
        rig.service.sendMessage(message);
        rig.drain();
        return message;
    }

    private Message row(final String uuid) {
        for (final Message m : rig.service.databaseBackend.getMessages(conversation, 50)) {
            if (m.getUuid().equals(uuid)) {
                return m;
            }
        }
        throw new AssertionError("no row " + uuid);
    }

    @Test
    public void plainPmGoesToSendMessageWithNoEncryption() throws Exception {
        final int from = rig.glue().calls.size();
        final Message message = new Message(conversation, "psst", Message.ENCRYPTION_NONE);
        message.setCounterpart(Jid.of(ROOM_TEXT + "/bob"));
        message.setType(Message.TYPE_PRIVATE);
        sendToRoom(message);
        assertEquals(
                List.of(
                        "sendMessage "
                                + ROOM_TEXT
                                + "/bob psst {\"id\":\""
                                + message.getUuid()
                                + "\"}"),
                rig.callsAfter(from));
    }

    @Test
    public void omemoPmGoesToSendEncryptedWithRoomNick() throws Exception {
        final int from = rig.glue().calls.size();
        final Message message = new Message(conversation, "secret", Message.ENCRYPTION_AXOLOTL);
        message.setCounterpart(Jid.of(ROOM_TEXT + "/bob"));
        message.setType(Message.TYPE_PRIVATE);
        sendToRoom(message);
        assertEquals(
                List.of(
                        "sendEncrypted "
                                + ROOM_TEXT
                                + "/bob secret {\"id\":\""
                                + message.getUuid()
                                + "\"}"),
                rig.callsAfter(from));
    }

    @Test
    public void omemoPmNotAllowedFailsTheRow() throws Exception {
        final int from = rig.glue().calls.size();
        final Message message = new Message(conversation, "secret", Message.ENCRYPTION_AXOLOTL);
        message.setCounterpart(Jid.of(ROOM_TEXT + "/bob"));
        message.setType(Message.TYPE_PRIVATE);
        sendToRoom(message);
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"SendEncrypted\",\"error\":{\"code\":\"notAllowed\","
                        + "\"condition\":\"\",\"status\":0,\"text\":\"room not"
                        + " non-anonymous\"}}");
        rig.drain();
        assertEquals(Message.STATUS_SEND_FAILED, row(message.getUuid()).getStatus());
    }
}
