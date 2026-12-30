package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.siproxygo.entities.Account;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.entities.Transferable;
import com.siproxygo.ui.util.SendButtonAction;
import com.siproxygo.ui.util.SendButtonTool;
import com.siproxygo.xmpp.Jid;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class UploadHandlerTest {

    private static final Jid BOB = Jid.of("bob@example.org");
    private static final String URL = "https://up.example.org/abc/doc.txt";
    private static final GlueError BISAT_NOT_CONNECTED =
            new GlueError("notConnected", "bisat: upload: bisat: not connected");

    private Rig rig;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
    }

    private EventPipe pipe() throws Exception {
        final Field field = rig.connection.getClass().getDeclaredField("pipe");
        field.setAccessible(true);
        return (EventPipe) field.get(rig.connection);
    }

    private void result(final int call, final GlueError error, final String value)
            throws Exception {
        final String errorField = error == null ? "" : ",\"error\":" + errorJson(error);
        rig.emit(
                "result",
                "{\"id\":\"req-" + call + "\",\"op\":\"X\"" + errorField + ",\"value\":" + value + "}");
    }

    private static String errorJson(final GlueError error) {
        return "{\"code\":\""
                + error.code()
                + "\",\"condition\":\""
                + error.condition()
                + "\",\"status\":"
                + error.status()
                + ",\"text\":\""
                + error.text()
                + "\"}";
    }

    private void progress(final int call, final long done, final long total) throws Exception {
        rig.emit(
                "progress",
                "{\"reqId\":\"req-" + call + "\",\"done\":" + done + ",\"total\":" + total + "}");
    }

    private void serviceResult(final String value) throws Exception {
        result(rig.glue().calls.indexOf("uploadService"), null, value);
    }

    private int lastCall() {
        return rig.glue().calls.size() - 1;
    }


    private final List<String> progress = new ArrayList<>();
    private final List<ResultHandler.Result> results = new ArrayList<>();

    private void callWithProgress() throws Exception {
        pipe().call(
                "UploadFile",
                glue -> glue.uploadFile("/x", "x", "", false),
                results::add,
                (done, total) -> progress.add(done + "/" + total));
        rig.drain();
    }

    @Test
    public void progressBeforeCallIsDropped() throws Exception {
        final int next = rig.glue().calls.size();
        progress(next, 1, 10);
        callWithProgress();
        assertEquals(next, lastCall());
        assertEquals(List.of(), progress);
    }

    @Test
    public void progressReachesListener() throws Exception {
        callWithProgress();
        progress(lastCall(), 5, 10);
        assertEquals(List.of("5/10"), progress);
    }

    @Test
    public void resultAfterProgressEndsCall() throws Exception {
        callWithProgress();
        progress(lastCall(), 10, 10);
        result(lastCall(), null, "{}");
        assertEquals(1, results.size());
        assertTrue(results.get(0).ok());
    }

    @Test
    public void progressAfterResultIsDropped() throws Exception {
        callWithProgress();
        result(lastCall(), null, "{}");
        progress(lastCall(), 10, 10);
        assertEquals(List.of(), progress);
    }


    private Message sendFile(final int encryption) throws Exception {
        serviceResult("{\"jid\":\"upload.example.org\",\"maxSize\":100000}");
        final Message message = fileRow(encryption);
        rig.service.sendMessage(message);
        Rig.waitFor(() -> rig.glue().calls.get(lastCall()).startsWith("uploadFile"));
        rig.drain();
        return message;
    }

    private Message fileRow(final int encryption) throws Exception {
        final File file = new File(rig.app.getFilesDir(), "doc.txt");
        Files.write(file.toPath(), "hello file".getBytes());
        final Conversation conversation =
                rig.service.findOrCreateConversation(rig.account, BOB, false, false);
        final Message message = new Message(conversation, "", encryption);
        message.setCounterpart(conversation.getNextCounterpart());
        message.setType(Message.TYPE_FILE);
        message.setRelativeFilePath(new Message.StorageLocation(file, false));
        return message;
    }

    private Message row(final Message message) {
        final var conversation = rig.service.find(rig.account, BOB);
        for (final Message m : rig.service.databaseBackend.getMessages(conversation, 50)) {
            if (m.getUuid().equals(message.getUuid())) {
                return m;
            }
        }
        throw new AssertionError("no row " + message.getUuid());
    }

    @Test
    public void uploadOkSendsFilesOption() throws Exception {
        final Message message = sendFile(Message.ENCRYPTION_NONE);
        final int upload = lastCall();
        assertEquals("uploadFile doc.txt text/plain false", rig.glue().calls.get(upload));
        assertEquals(Message.STATUS_UNSEND, row(message).getStatus());
        final Transferable transferable = message.getTransferable();
        assertEquals(Transferable.STATUS_UPLOADING, transferable.getStatus());
        progress(upload, 5, 10);
        assertEquals(50, transferable.getProgress());
        result(upload, null, "{\"name\":\"doc.txt\",\"size\":10,\"urls\":[\"" + URL + "\"]}");
        assertNull(message.getTransferable());
        assertEquals(URL, row(message).getFileParams().url);
        final String send = rig.glue().calls.get(lastCall());
        assertTrue(send, send.startsWith("sendMessage bob@example.org  {\"files\":[{"));
        assertTrue(send, send.contains("\"urls\":[\"" + URL + "\"]"));
        assertTrue(send, send.contains("\"name\":\"doc.txt\""));
        assertTrue(send, send.contains("\"mediaType\":\"text/plain\""));
        assertTrue(send, send.contains("\"size\":10"));
        assertTrue(send, send.endsWith(",\"id\":\"" + message.getUuid() + "\"}"));
        assertEquals(Message.STATUS_UNSEND, row(message).getStatus());
    }

    @Test
    public void omemoUploadIsEncryptedAndSentEncrypted() throws Exception {
        final Message message = sendFile(Message.ENCRYPTION_AXOLOTL);
        final int upload = lastCall();
        assertEquals("uploadFile doc.txt text/plain true", rig.glue().calls.get(upload));
        final String aesgcm = "aesgcm://up.example.org/abc/doc.txt#00ff";
        result(upload, null, "{\"name\":\"doc.txt\",\"size\":26,\"urls\":[\"" + aesgcm + "\"]}");
        final String send = rig.glue().calls.get(lastCall());
        assertTrue(send, send.startsWith("sendEncrypted bob@example.org  {\"files\":[{"));
        assertTrue(send, send.contains("\"urls\":[\"" + aesgcm + "\"]"));
        assertEquals(aesgcm, row(message).getFileParams().url);
    }

    @Test
    public void uploadErrorFailsRowWithoutRetry() throws Exception {
        final Message message = sendFile(Message.ENCRYPTION_NONE);
        final int upload = lastCall();
        result(upload, new GlueError("http", "", 500, "put: status 500"), "null");
        final Message saved = row(message);
        assertEquals(Message.STATUS_SEND_FAILED, saved.getStatus());
        assertEquals("http: put: status 500", saved.getErrorMessage());
        assertNull(message.getTransferable());
        assertEquals(upload, lastCall());
    }

    @Test
    public void uploadNotConnectedLeavesRowWaiting() throws Exception {
        final Message message = sendFile(Message.ENCRYPTION_NONE);
        final int upload = lastCall();
        result(upload, ResultHandler.NOT_CONNECTED, "null");
        assertEquals(Message.STATUS_WAITING, row(message).getStatus());
        assertNull(message.getTransferable());
        assertEquals(upload, lastCall());
    }

    @Test
    public void uploadStoppedLeavesRowWaiting() throws Exception {
        final Message message = sendFile(Message.ENCRYPTION_NONE);
        final int upload = lastCall();
        result(upload, ResultHandler.STOPPED, "null");
        assertEquals(Message.STATUS_WAITING, row(message).getStatus());
        assertNull(message.getTransferable());
        assertEquals(upload, lastCall());
    }

    @Test
    public void uploadBisatNotConnectedLeavesRowWaiting() throws Exception {
        final Message message = sendFile(Message.ENCRYPTION_NONE);
        result(lastCall(), BISAT_NOT_CONNECTED, "null");
        assertEquals(Message.STATUS_WAITING, row(message).getStatus());
    }

    @Test
    public void serviceResultUploadsWaitingFile() throws Exception {
        final Message message = fileRow(Message.ENCRYPTION_NONE);
        final int before = rig.glue().calls.size();
        rig.service.sendMessage(message);
        rig.drain();
        assertEquals(Message.STATUS_WAITING, row(message).getStatus());
        assertEquals(before, rig.glue().calls.size());
        serviceResult("{\"jid\":\"upload.example.org\",\"maxSize\":100000}");
        Rig.waitFor(() -> rig.glue().calls.get(lastCall()).startsWith("uploadFile"));
        rig.drain();
        assertEquals("uploadFile doc.txt text/plain false", rig.glue().calls.get(lastCall()));
        assertEquals(Message.STATUS_UNSEND, row(message).getStatus());
    }

    @Test
    public void cancelMidUploadCallsGlueCancel() throws Exception {
        final Message message = sendFile(Message.ENCRYPTION_NONE);
        final int upload = lastCall();
        progress(upload, 3, 10);
        message.getTransferable().cancel();
        rig.drain();
        assertEquals(List.of("req-" + upload), rig.glue().cancels);
        result(upload, ResultHandler.CANCELED, "null");
        final Message saved = row(message);
        assertEquals(Message.STATUS_SEND_FAILED, saved.getStatus());
        assertEquals(Message.ERROR_MESSAGE_CANCELLED, saved.getErrorMessage());
        assertEquals(upload, lastCall());
    }


    @Test
    public void onlineAsksForUploadService() {
        assertTrue(rig.glue().calls.toString(), rig.glue().calls.contains("uploadService"));
    }

    @Test
    public void serviceMaxSizeLimitsUpload() throws Exception {
        assertFalse(rig.account.httpUploadAvailable());
        serviceResult("{\"jid\":\"upload.example.org\",\"maxSize\":1000}");
        assertTrue(rig.account.httpUploadAvailable(1000));
        assertFalse(rig.account.httpUploadAvailable(1001));
        assertTrue(rig.account.httpUploadAvailable());
        assertEquals(1000, rig.connection.uploads().maxSize());
        assertTrue(rig.saved().isOptionSet(Account.OPTION_HTTP_UPLOAD_AVAILABLE));
    }

    @Test
    public void serviceWithoutMaxTakesAnySize() throws Exception {
        serviceResult("{\"jid\":\"upload.example.org\",\"maxSize\":0}");
        assertTrue(rig.account.httpUploadAvailable(Long.MAX_VALUE));
    }

    @Test
    public void serviceErrorHidesUpload() throws Exception {
        serviceResult("{\"jid\":\"upload.example.org\",\"maxSize\":1000}");
        rig.connection.uploads().requestService();
        rig.drain();
        result(
                rig.glue().calls.lastIndexOf("uploadService"),
                new GlueError("notSupported", "cancel: not supported"),
                "null");
        assertFalse(rig.account.httpUploadAvailable(0));
        assertFalse(rig.account.httpUploadAvailable());
        assertEquals(-1, rig.connection.uploads().maxSize());
        assertFalse(rig.saved().isOptionSet(Account.OPTION_HTTP_UPLOAD_AVAILABLE));
    }

    @Test
    public void serviceStoppedKeepsUpload() throws Exception {
        serviceResult("{\"jid\":\"upload.example.org\",\"maxSize\":1000}");
        rig.connection.uploads().requestService();
        rig.drain();
        result(rig.glue().calls.lastIndexOf("uploadService"), ResultHandler.STOPPED, "null");
        assertTrue(rig.account.httpUploadAvailable(0));
        assertEquals(1000, rig.connection.uploads().maxSize());
        assertTrue(rig.saved().isOptionSet(Account.OPTION_HTTP_UPLOAD_AVAILABLE));
    }

    @Test
    public void serviceBisatNotConnectedKeepsUpload() throws Exception {
        serviceResult("{\"jid\":\"upload.example.org\",\"maxSize\":1000}");
        rig.connection.uploads().requestService();
        rig.drain();
        result(rig.glue().calls.lastIndexOf("uploadService"), BISAT_NOT_CONNECTED, "null");
        assertEquals(1000, rig.connection.uploads().maxSize());
        assertTrue(rig.saved().isOptionSet(Account.OPTION_HTTP_UPLOAD_AVAILABLE));
    }

    @Test
    public void groupChatQuickActionFollowsService() throws Exception {
        final Conversation room =
                rig.service.findOrCreateConversation(
                        rig.account, Jid.of("room@conference.example.org"), true, false);
        assertEquals(SendButtonAction.TEXT, SendButtonTool.getAction(rig.app, room, ""));
        serviceResult("{\"jid\":\"upload.example.org\",\"maxSize\":1000}");
        assertEquals(SendButtonAction.RECORD_VOICE, SendButtonTool.getAction(rig.app, room, ""));
    }
}
