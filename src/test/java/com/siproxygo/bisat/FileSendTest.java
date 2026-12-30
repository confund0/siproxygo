package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.siproxygo.entities.Contact;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.entities.Transferable;
import com.siproxygo.xmpp.Jid;
import java.io.File;
import java.nio.file.Files;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class FileSendTest {

    private static final Jid BOB = Jid.of("bob@example.org");
    private static final Jid BOB_PHONE = Jid.of("bob@example.org/phone");
    private static final Jid ROOM = Jid.of("room@conference.example.org");

    private Rig rig;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        rig.account.getRoster().getContact(BOB).setOption(Contact.Options.IN_ROSTER);
    }

    private void bobOnline() throws Exception {
        rig.emit(
                "presence",
                "{\"from\":\"bob@example.org/phone\",\"available\":true,\"show\":\"\","
                        + "\"status\":\"\",\"priority\":0}");
    }

    private Message fileRow(final Jid with, final int encryption) throws Exception {
        final File file = new File(rig.app.getFilesDir(), "doc.txt");
        Files.write(file.toPath(), "hello file".getBytes());
        final Conversation conversation =
                rig.service.findOrCreateConversation(
                        rig.account, with, with.equals(ROOM), false);
        final Message message = new Message(conversation, "", encryption);
        message.setType(Message.TYPE_FILE);
        message.setRelativeFilePath(new Message.StorageLocation(file, false));
        return message;
    }

    private Message send(final Jid counterpart, final int encryption) throws Exception {
        final Message message = fileRow(BOB, encryption);
        message.setCounterpart(counterpart);
        message.setStatus(Message.STATUS_WAITING);
        ((Conversation) message.getConversation()).add(message);
        rig.service.databaseBackend.createMessage(message);
        rig.connection.fileTransfers().send(message);
        rig.drain();
        rig.drain();
        return message;
    }

    private Message row(final Message message) {
        final var conversation = (Conversation) message.getConversation();
        for (final Message m : rig.service.databaseBackend.getMessages(conversation, 50)) {
            if (m.getUuid().equals(message.getUuid())) {
                return m;
            }
        }
        throw new AssertionError("no row " + message.getUuid());
    }

    private int lastCall() {
        return rig.glue().calls.size() - 1;
    }

    private String last() {
        return rig.glue().calls.get(lastCall());
    }

    private void progress(final int call, final long done, final long total) throws Exception {
        rig.emit(
                "progress",
                "{\"reqId\":\"req-" + call + "\",\"done\":" + done + ",\"total\":" + total + "}");
    }

    private void result(final int call, final String errorJson, final String value)
            throws Exception {
        final String error = errorJson == null ? "" : ",\"error\":" + errorJson;
        rig.emit(
                "result",
                "{\"id\":\"req-" + call + "\",\"op\":\"SendFile\"" + error + ",\"value\":" + value
                        + "}");
    }

    @Test
    public void fullJidStatusesFollowTheSession() throws Exception {
        final Message message = send(BOB_PHONE, Message.ENCRYPTION_NONE);
        final int call = lastCall();
        assertEquals("sendFile bob@example.org/phone doc.txt text/plain false", last());
        assertEquals(Message.STATUS_OFFERED, row(message).getStatus());
        final Transferable transferable = message.getTransferable();
        assertEquals(Transferable.STATUS_UPLOADING, transferable.getStatus());
        assertEquals(10L, (long) transferable.getFileSize());
        progress(call, 5, 10);
        assertEquals(Message.STATUS_UNSEND, row(message).getStatus());
        assertEquals(50, transferable.getProgress());
        result(call, null, "{\"sid\":\"s1\",\"bytes\":10}");
        assertEquals(Message.STATUS_SEND_RECEIVED, row(message).getStatus());
        assertNull(message.getTransferable());
        assertEquals(call, lastCall());
    }

    @Test
    public void bareCounterpartSendsToBareJid() throws Exception {
        send(BOB, Message.ENCRYPTION_NONE);
        assertEquals("sendFile bob@example.org doc.txt text/plain false", last());
    }

    @Test
    public void transferEndedFailsRow() throws Exception {
        final Message message = send(BOB_PHONE, Message.ENCRYPTION_NONE);
        result(
                lastCall(),
                "{\"code\":\"transferEnded\",\"condition\":\"decline\",\"text\":\"no\","
                        + "\"by\":\"peer\"}",
                "null");
        final Message saved = row(message);
        assertEquals(Message.STATUS_SEND_FAILED, saved.getStatus());
        assertEquals("transferEnded: no", saved.getErrorMessage());
        assertNull(message.getTransferable());
    }

    @Test
    public void cancelCancelsRequest() throws Exception {
        final Message message = send(BOB_PHONE, Message.ENCRYPTION_NONE);
        final int call = lastCall();
        message.getTransferable().cancel();
        rig.drain();
        assertEquals(List.of("req-" + call), rig.glue().cancels);
        result(call, "{\"code\":\"canceled\",\"text\":\"canceled\"}", "null");
        final Message saved = row(message);
        assertEquals(Message.STATUS_SEND_FAILED, saved.getStatus());
        assertEquals(Message.ERROR_MESSAGE_CANCELLED, saved.getErrorMessage());
        assertNull(message.getTransferable());
    }

    @Test
    public void omemoRowSendsEncrypted() throws Exception {
        final Message message = send(BOB_PHONE, Message.ENCRYPTION_AXOLOTL);
        assertEquals("sendFile bob@example.org/phone doc.txt text/plain true", last());
        assertEquals(Message.STATUS_OFFERED, row(message).getStatus());
    }

    @Test
    public void noDeviceFailsRow() throws Exception {
        final Message message = send(BOB_PHONE, Message.ENCRYPTION_AXOLOTL);
        result(lastCall(), "{\"code\":\"noDevice\",\"text\":\"no device\"}", "null");
        final Message saved = row(message);
        assertEquals(Message.STATUS_SEND_FAILED, saved.getStatus());
        assertEquals("noDevice: no device", saved.getErrorMessage());
        assertNull(message.getTransferable());
    }

    @Test
    public void pgpRowIsBlocked() throws Exception {
        for (final int encryption :
                new int[] {Message.ENCRYPTION_PGP, Message.ENCRYPTION_DECRYPTED}) {
            final int before = rig.glue().calls.size();
            final Message message = send(BOB_PHONE, encryption);
            assertEquals(before, rig.glue().calls.size());
            assertEquals(Message.STATUS_SEND_FAILED, row(message).getStatus());
            assertNull(message.getTransferable());
        }
    }

    @Test
    public void notConnectedWaits() throws Exception {
        final Message message = send(BOB_PHONE, Message.ENCRYPTION_NONE);
        result(lastCall(), "{\"code\":\"notConnected\",\"text\":\"bisat: not connected\"}", "null");
        assertEquals(Message.STATUS_WAITING, row(message).getStatus());
        assertNull(message.getTransferable());
    }

    @Test
    public void stoppedWaits() throws Exception {
        final Message message = send(BOB_PHONE, Message.ENCRYPTION_NONE);
        result(lastCall(), "{\"code\":\"stopped\",\"text\":\"stopped\"}", "null");
        assertEquals(Message.STATUS_WAITING, row(message).getStatus());
        assertNull(message.getTransferable());
    }

    @Test
    public void noUploadServiceSendsOverJingle() throws Exception {
        bobOnline();
        final Message message = fileRow(BOB, Message.ENCRYPTION_NONE);
        rig.service.sendMessage(message);
        Rig.waitFor(() -> last().startsWith("sendFile"));
        rig.drain();
        assertEquals("sendFile bob@example.org/phone doc.txt text/plain false", last());
        assertEquals(Message.STATUS_OFFERED, row(message).getStatus());
    }

    @Test
    public void roomFileTakesUploadPath() throws Exception {
        final Message message = fileRow(ROOM, Message.ENCRYPTION_NONE);
        rig.emit(
                "roomJoined",
                "{\"room\":\"room@conference.example.org\",\"nick\":\"alice\",\"codes\":[110],"
                        + "\"rejoin\":false,\"occupant\":{\"nick\":\"alice\","
                        + "\"jid\":\"alice@example.org/SiproxyGo.abcd\",\"affiliation\":\"member\","
                        + "\"role\":\"participant\",\"show\":\"\",\"status\":\"\",\"self\":true,"
                        + "\"occupantId\":\"oid-a\"}}");
        assertTrue(((Conversation) message.getConversation()).getMucOptions().online());
        rig.service.sendMessage(message);
        Rig.waitFor(() -> last().startsWith("uploadFile"));
        rig.drain();
        assertEquals("uploadFile doc.txt text/plain false", last());
        assertFalse(rig.glue().calls.stream().anyMatch(c -> c.startsWith("sendFile")));
    }
}
