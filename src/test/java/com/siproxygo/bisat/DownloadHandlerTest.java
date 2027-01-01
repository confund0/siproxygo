package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.preference.PreferenceManager;
import com.siproxygo.AppSettings;
import com.siproxygo.R;
import com.siproxygo.entities.Contact;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.entities.Transferable;
import com.siproxygo.services.CountingNotificationService;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.utils.MessageUtils;
import com.siproxygo.xmpp.Jid;
import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class DownloadHandlerTest {

    private static final Jid BOB = Jid.of("bob@example.org");
    private static final String URL = "https://up.example.org/abc/photo.jpg";
    private static final long SMALL = 1000;
    private static final long BIG = 10_000_000;
    private static final long AUTO_ACCEPT = 524288;

    private Rig rig;
    private CountingNotificationService alerts;
    private XmppConnectionService.OnShowErrorToast toastListener;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        rig.account.getRoster().getContact(BOB).setOption(Contact.Options.IN_ROSTER);
        alerts = CountingNotificationService.install(rig.service);
    }

    private void receive(final String id, final long size) throws Exception {
        final String file =
                "{\"id\":\"f\",\"name\":\"photo.jpg\","
                        + (size > 0 ? "\"size\":" + size + "," : "")
                        + "\"hashes\":{\"sha-256\":\"q83vEjRWeJA=\"},\"urls\":[\""
                        + URL
                        + "\"]}";
        rig.emit(
                "message",
                "{\"id\":\""
                        + id
                        + "\",\"from\":\"bob@example.org/phone\","
                        + "\"to\":\"alice@example.org/SiproxyGo.abcd\",\"type\":\"chat\","
                        + "\"body\":\""
                        + URL
                        + "\",\"stanzaId\":\"s-"
                        + id
                        + "\",\"sent\":false,\"delay\":0,\"device\":0,\"markable\":true,"
                        + "\"files\":["
                        + file
                        + "],\"refId\":\""
                        + id
                        + "\"}");
    }

    private Message message(final String id) {
        final Conversation conversation = rig.service.find(rig.account, BOB);
        final Message message = conversation.findMessageWithUuidOrRemoteId(id, null, true);
        assertNotNull(message);
        return message;
    }

    private List<Message> rows() {
        return rig.service.databaseBackend.getMessages(rig.service.find(rig.account, BOB), 5);
    }

    private List<Integer> toasts() {
        final List<Integer> toasts = new CopyOnWriteArrayList<>();
        toastListener = toasts::add;
        rig.service.setOnShowErrorToastListener(toastListener);
        return toasts;
    }

    private List<String> calls() {
        return rig.glue().calls;
    }

    private int lastCall() {
        return calls().size() - 1;
    }

    private void result(final int call, final GlueError error, final String value)
            throws Exception {
        final String errorField = error == null ? "" : ",\"error\":" + errorJson(error);
        rig.emit(
                "result",
                "{\"id\":\"req-" + call + "\",\"op\":\"Download\"" + errorField + ",\"value\":" + value + "}");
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

    private static File dest(final String call) {
        return new File(call.substring(call.lastIndexOf(' ') + 1));
    }

    @Test
    public void smallFileDownloadsWithoutTap() throws Exception {
        receive("m1", SMALL);
        final String call = calls().get(lastCall());
        assertTrue(call, call.startsWith("download {"));
        assertTrue(call, call.contains("\"hashes\":{\"sha-256\":\"q83vEjRWeJA=\"}"));
        assertTrue(call, call.contains("\"size\":" + SMALL));
        final Message message = message("m1");
        assertEquals(Transferable.STATUS_DOWNLOADING, message.getTransferable().getStatus());
        assertEquals(0, alerts.pushed);
        rig.emit(
                "progress", "{\"reqId\":\"req-" + lastCall() + "\",\"done\":500,\"total\":1000}");
        assertEquals(50, message.getTransferable().getProgress());

        final File partial = dest(call);
        Files.write(partial.toPath(), "jpeg".getBytes());
        result(lastCall(), null, "{\"bytes\":4}");
        assertNull(message.getTransferable());
        assertEquals(Message.TYPE_IMAGE, message.getType());
        final File file = rig.service.getFileBackend().getFile(message);
        assertTrue(file.getPath(), file.getName().endsWith(".jpg"));
        assertEquals("jpeg", new String(Files.readAllBytes(file.toPath())));
        final Message saved = rows().get(0);
        assertEquals(Message.TYPE_IMAGE, saved.getType());
        assertEquals(URL, saved.getFileParams().url);
    }

    @Test
    public void bigFileWaitsForTap() throws Exception {
        final int before = calls().size();
        receive("m1", BIG);
        assertEquals(before, calls().size());
        final Message message = message("m1");
        assertEquals(Transferable.STATUS_OFFER, message.getTransferable().getStatus());
        assertEquals(BIG, (long) message.getTransferable().getFileSize());
        assertEquals(1, alerts.pushed);

        message.getTransferable().start();
        rig.drain();
        rig.drain();
        final String call = calls().get(lastCall());
        assertTrue(call, call.startsWith("download {"));
        assertTrue(call, call.contains("\"hashes\""));
        assertEquals(Transferable.STATUS_DOWNLOADING, message.getTransferable().getStatus());
    }

    @Test
    public void unknownSizeDownloadsWithAutoAcceptCap() throws Exception {
        receive("m1", 0);
        final String call = calls().get(lastCall());
        assertTrue(call, call.startsWith("download {"));
        assertTrue(call, call.contains(" max=" + AUTO_ACCEPT + " "));
        assertEquals(Transferable.STATUS_DOWNLOADING, message("m1").getTransferable().getStatus());
    }

    @Test
    public void knownSizePassesAutoAcceptCap() throws Exception {
        receive("m1", SMALL);
        final String call = calls().get(lastCall());
        assertTrue(call, call.contains(" max=" + AUTO_ACCEPT + " "));
    }

    @Test
    public void overMaxBecomesOfferAndTapHasNoCap() throws Exception {
        final List<Integer> toasts = toasts();
        receive("m1", 0);
        final Message message = message("m1");
        result(lastCall(), new GlueError(DownloadHandler.OVER_MAX_CODE, "over max"), "null");
        assertEquals(Transferable.STATUS_OFFER, message.getTransferable().getStatus());
        assertNull(message.getTransferable().getFileSize());
        assertEquals(List.of(), toasts);
        assertEquals(1, alerts.pushed);

        message.getTransferable().start();
        rig.drain();
        rig.drain();
        final String call = calls().get(lastCall());
        assertTrue(call, call.startsWith("download {"));
        assertTrue(call, call.contains(" max=0 "));
        assertEquals(Transferable.STATUS_DOWNLOADING, message.getTransferable().getStatus());
    }

    @Test
    public void neverSettingDownloadsNothing() throws Exception {
        PreferenceManager.getDefaultSharedPreferences(rig.app)
                .edit()
                .putString(AppSettings.AUTO_ACCEPT_FILE_SIZE, "0")
                .commit();
        final int before = calls().size();
        receive("m1", 0);
        receive("m2", SMALL);
        assertEquals(before, calls().size());
        assertNull(message("m1").getTransferable());
        assertNull(message("m2").getTransferable());
        assertEquals(2, alerts.pushed);
    }

    @Test
    public void tapErrorToastByCode() throws Exception {
        final List<Integer> toasts = toasts();
        receive("m1", BIG);
        final Message message = message("m1");
        for (final GlueError error :
                List.of(
                        new GlueError("notConnected", "bisat: download: bisat: not connected"),
                        new GlueError("net", "dial tcp: connection refused"),
                        new GlueError("http", "", 404, "download: status 404 Not Found"),
                        new GlueError("fileMismatch", "download: downloaded file does not match"),
                        new GlueError("invalidArgument", "create: permission denied"))) {
            rig.connection.downloads().download(message);
            rig.drain();
            rig.drain();
            result(lastCall(), error, "null");
            assertNull(message.getTransferable());
        }
        assertEquals(
                List.of(
                        R.string.download_failed_could_not_connect,
                        R.string.download_failed_could_not_connect,
                        R.string.download_failed_file_not_found,
                        R.string.download_failed_invalid_file,
                        R.string.download_failed_could_not_write_file),
                toasts);
    }

    @Test
    public void tapStoppedHasNoToast() throws Exception {
        final List<Integer> toasts = toasts();
        receive("m1", BIG);
        final Message message = message("m1");
        rig.connection.downloads().download(message);
        rig.drain();
        rig.drain();
        result(lastCall(), ResultHandler.STOPPED, "null");
        assertNull(message.getTransferable());
        assertEquals(List.of(), toasts);
    }

    @Test
    public void autoStoppedOrNotConnectedBecomesOffer() throws Exception {
        final List<Integer> toasts = toasts();
        receive("m1", SMALL);
        result(lastCall(), ResultHandler.STOPPED, "null");
        receive("m2", SMALL);
        result(
                lastCall(),
                new GlueError("notConnected", "bisat: download: bisat: not connected"),
                "null");
        assertEquals(Transferable.STATUS_OFFER, message("m1").getTransferable().getStatus());
        assertEquals(Transferable.STATUS_OFFER, message("m2").getTransferable().getStatus());
        assertEquals(List.of(), toasts);
        assertEquals(2, alerts.pushed);
    }

    @Test
    public void tapOnRowDownloadsAnySize() throws Exception {
        receive("m1", BIG);
        final Message message = message("m1");
        message.setTransferable(null);
        assertTrue(MessageUtils.unInitiatedButKnownSize(message));
        rig.connection.downloads().download(message);
        rig.drain();
        rig.drain();
        final String call = calls().get(lastCall());
        final String file = "{\"urls\":[\"" + URL.replace("/", "\\/") + "\"],\"size\":" + BIG + "}";
        assertTrue(call, call.startsWith("download " + file + " "));
    }

    @Test
    public void downloadErrorLeavesRowToTapAgain() throws Exception {
        receive("m1", SMALL);
        final Message message = message("m1");
        result(lastCall(), new GlueError("http", "", 404, "download: status 404 Not Found"), "null");
        assertNull(message.getTransferable());
        assertEquals(Message.TYPE_TEXT, message.getType());
        assertTrue(MessageUtils.unInitiatedButKnownSize(message));
        assertEquals(1, alerts.pushed);
    }

    @Test
    public void cancelMidDownloadCallsGlueCancel() throws Exception {
        receive("m1", SMALL);
        final int download = lastCall();
        final Message message = message("m1");
        message.getTransferable().cancel();
        rig.drain();
        assertEquals(List.of("req-" + download), rig.glue().cancels);
        result(download, ResultHandler.CANCELED, "null");
        assertNull(message.getTransferable());
        assertEquals(download, lastCall());
    }

    @Test
    public void secondDeliveryDownloadsOnce() throws Exception {
        receive("m1", SMALL);
        final int count = calls().size();
        receive("m1", SMALL);
        assertEquals(count, calls().size());
        assertEquals(1, rows().size());
    }

    @Test
    public void strangerFileIsNotDownloaded() throws Exception {
        rig.account.getRoster().getContact(BOB).resetOption(Contact.Options.IN_ROSTER);
        final int before = calls().size();
        receive("m1", SMALL);
        assertEquals(before, calls().size());
        assertNull(message("m1").getTransferable());
        assertEquals(1, alerts.pushed);
    }
}
