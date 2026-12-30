package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.siproxygo.entities.Contact;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.entities.Transferable;
import com.siproxygo.services.CountingNotificationService;
import com.siproxygo.xmpp.Jid;
import java.io.File;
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
public class FileTransferTest {

    private static final Jid BOB = Jid.of("bob@example.org");
    private static final long SMALL = 1000;
    private static final long BIG = 10_000_000;

    private Rig rig;
    private CountingNotificationService alerts;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        rig.account.getRoster().getContact(BOB).setOption(Contact.Options.IN_ROSTER);
        alerts = CountingNotificationService.install(rig.service);
    }

    private void offer(final String sid, final long size) throws Exception {
        rig.emit(
                "fileOffer",
                "{\"sid\":\""
                        + sid
                        + "\",\"from\":\"bob@example.org/phone\",\"name\":\"photo.jpg\","
                        + "\"size\":"
                        + size
                        + ",\"mediaType\":\"image/jpeg\",\"date\":0}");
    }

    private void ended(final String sid, final String reason) throws Exception {
        rig.emit(
                "fileOfferEnded",
                "{\"sid\":\""
                        + sid
                        + "\",\"from\":\"bob@example.org/phone\",\"reason\":\""
                        + reason
                        + "\"}");
    }

    private Conversation conversation() {
        return rig.service.find(rig.account, BOB);
    }

    private Message message(final String sid) {
        final Message message = conversation().findMessageWithRemoteId(sid, BOB);
        assertNotNull(message);
        return message;
    }

    private List<Message> rows() {
        return rig.service.databaseBackend.getMessages(conversation(), 5);
    }

    private List<String> calls() {
        return rig.glue().calls;
    }

    private int lastCall() {
        return calls().size() - 1;
    }

    private void result(final int call, final GlueError error, final String value)
            throws Exception {
        final String errorField =
                error == null
                        ? ""
                        : ",\"error\":{\"code\":\""
                                + error.code()
                                + "\",\"condition\":\""
                                + error.condition()
                                + "\",\"text\":\""
                                + error.text()
                                + "\"}";
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + call
                        + "\",\"op\":\"AcceptFile\""
                        + errorField
                        + ",\"value\":"
                        + value
                        + "}");
    }

    private static File dest(final String call) {
        return new File(call.substring(call.lastIndexOf(' ') + 1));
    }

    private void tap(final Message message) throws Exception {
        message.getTransferable().start();
        rig.drain();
        rig.drain();
    }

    @Test
    public void bigOfferWaitsInMemoryOnly() throws Exception {
        final int before = calls().size();
        offer("s1", BIG);
        assertEquals(before, calls().size());
        final Message message = message("s1");
        assertEquals(Message.STATUS_RECEIVED, message.getStatus());
        assertEquals(Message.ENCRYPTION_NONE, message.getEncryption());
        assertEquals(BOB, message.getCounterpart());
        assertEquals(Transferable.STATUS_OFFER, message.getTransferable().getStatus());
        assertEquals(BIG, (long) message.getTransferable().getFileSize());
        assertFalse(message.isRead());
        assertEquals(1, alerts.pushed);
        assertEquals(List.of(), rows());
    }

    @Test
    public void smallOfferFromContactAcceptsAndSaves() throws Exception {
        offer("s1", SMALL);
        final String call = calls().get(lastCall());
        assertTrue(call, call.startsWith("acceptFile s1 max=0 "));
        final Message message = message("s1");
        assertEquals(Transferable.STATUS_DOWNLOADING, message.getTransferable().getStatus());
        assertEquals(0, alerts.pushed);
        rig.emit(
                "progress", "{\"reqId\":\"req-" + lastCall() + "\",\"done\":500,\"total\":1000}");
        assertEquals(50, message.getTransferable().getProgress());

        Files.write(dest(call).toPath(), "jpeg".getBytes());
        result(lastCall(), null, "{\"bytes\":4,\"verified\":true}");
        assertNull(message.getTransferable());
        final File file = rig.service.getFileBackend().getFile(message);
        assertTrue(file.getPath(), file.getName().endsWith(".jpg"));
        assertTrue(file.getName().startsWith(message.getUuid()));
        assertEquals("jpeg", new String(Files.readAllBytes(file.toPath())));
        final Message saved = rows().get(0);
        assertEquals(message.getUuid(), saved.getUuid());
        assertEquals("s1", saved.getRemoteMsgId());
        assertEquals(Message.TYPE_IMAGE, saved.getType());
        assertFalse(message.isRead());
    }

    @Test
    public void strangerOfferWaitsForTap() throws Exception {
        rig.account.getRoster().getContact(BOB).resetOption(Contact.Options.IN_ROSTER);
        final int before = calls().size();
        offer("s1", SMALL);
        assertEquals(before, calls().size());
        assertEquals(Transferable.STATUS_OFFER, message("s1").getTransferable().getStatus());
        assertEquals(1, alerts.pushed);
    }

    @Test
    public void tapAcceptsAndSaves() throws Exception {
        offer("s1", BIG);
        final Message message = message("s1");
        tap(message);
        final String call = calls().get(lastCall());
        assertTrue(call, call.startsWith("acceptFile s1 max=0 "));
        assertEquals(Transferable.STATUS_DOWNLOADING, message.getTransferable().getStatus());
        Files.write(dest(call).toPath(), "jpeg".getBytes());
        result(lastCall(), null, "{\"bytes\":4,\"verified\":false}");
        assertNull(message.getTransferable());
        assertTrue(rig.service.getFileBackend().getFile(message).exists());
        assertEquals(1, rows().size());
    }

    @Test
    public void cancelBeforeAcceptDeclines() throws Exception {
        offer("s1", BIG);
        final Message message = message("s1");
        message.getTransferable().cancel();
        rig.drain();
        rig.drain();
        assertEquals("rejectFile s1 ", calls().get(lastCall()));
        assertEquals(Transferable.STATUS_CANCELLED, message.getTransferable().getStatus());
        assertEquals(List.of(), rig.glue().cancels);
        assertEquals(List.of(), rows());
    }

    @Test
    public void cancelAfterAcceptCancelsRequest() throws Exception {
        offer("s1", SMALL);
        final int accept = lastCall();
        final Message message = message("s1");
        message.getTransferable().cancel();
        rig.drain();
        assertEquals(List.of("req-" + accept), rig.glue().cancels);
        assertEquals(accept, lastCall());
        result(accept, ResultHandler.CANCELED, "null");
        assertEquals(Transferable.STATUS_CANCELLED, message.getTransferable().getStatus());
        assertEquals(List.of(), rows());
    }

    @Test
    public void cancelRightAfterTapCancelsRequest() throws Exception {
        offer("s1", BIG);
        final Message message = message("s1");
        message.getTransferable().start();
        message.getTransferable().cancel();
        rig.drain();
        rig.drain();
        rig.drain();
        assertTrue(calls().get(lastCall()).startsWith("acceptFile s1 "));
        assertEquals(List.of("req-" + lastCall()), rig.glue().cancels);
    }

    @Test
    public void offerEndedLeavesPlaceholder() throws Exception {
        offer("s1", BIG);
        offer("s2", BIG);
        ended("s1", "cancel");
        ended("s2", "connectivity-error");
        assertEquals(Transferable.STATUS_CANCELLED, message("s1").getTransferable().getStatus());
        assertEquals(Transferable.STATUS_FAILED, message("s2").getTransferable().getStatus());
        ended("s3", "cancel");
        assertTrue(Rig.log().contains("event=glue_file_offer_unknown"));
        assertEquals(List.of(), rows());
    }

    @Test
    public void glueStopFailsOpenOffers() throws Exception {
        offer("s1", BIG);
        offer("s2", SMALL);
        rig.reconnect();
        assertEquals(Transferable.STATUS_FAILED, message("s1").getTransferable().getStatus());
        assertEquals(Transferable.STATUS_FAILED, message("s2").getTransferable().getStatus());
        assertEquals(List.of(), rows());
    }

    @Test
    public void errorResultFailsOrCancels() throws Exception {
        offer("s1", SMALL);
        result(lastCall(), new GlueError("transferEnded", "connectivity-error", 0, ""), "null");
        assertEquals(Transferable.STATUS_FAILED, message("s1").getTransferable().getStatus());
        offer("s2", SMALL);
        result(lastCall(), new GlueError("transferEnded", "decline", 0, "no"), "null");
        assertEquals(Transferable.STATUS_CANCELLED, message("s2").getTransferable().getStatus());
        assertEquals(List.of(), rows());
    }

    @Test
    public void repeatOfferMakesOneRow() throws Exception {
        offer("s1", SMALL);
        final int count = calls().size();
        offer("s1", SMALL);
        assertEquals(count, calls().size());
        final List<Message> messages = new ArrayList<>();
        conversation().populateWithMessages(messages);
        assertEquals(1, messages.stream().filter(m -> "s1".equals(m.getRemoteMsgId())).count());
    }

    @Test
    public void omemoOfferMakesOmemoRow() throws Exception {
        rig.emit(
                "fileOffer",
                "{\"sid\":\"s1\",\"from\":\"bob@example.org/phone\",\"name\":\"photo.jpg\","
                        + "\"size\":"
                        + SMALL
                        + ",\"date\":0,\"device\":7,\"version\":1,\"trust\":3,"
                        + "\"fingerprint\":\"ab cd 01\"}");
        final Message message = message("s1");
        assertEquals(Message.ENCRYPTION_AXOLOTL, message.getEncryption());
        assertEquals(7, message.getOmemoDevice());
        assertEquals(3, message.getOmemoTrust());
        assertEquals("05abcd01", message.getFingerprint());
        final String call = calls().get(lastCall());
        Files.write(dest(call).toPath(), "jpeg".getBytes());
        result(lastCall(), null, "{\"bytes\":4,\"verified\":true}");
        final Message saved = rows().get(0);
        assertEquals(Message.ENCRYPTION_AXOLOTL, saved.getEncryption());
        assertEquals("05abcd01", saved.getFingerprint());
    }

    @Test
    public void plainOfferMakesPlainRow() throws Exception {
        offer("s1", BIG);
        final Message message = message("s1");
        assertEquals(Message.ENCRYPTION_NONE, message.getEncryption());
        assertEquals(0, message.getOmemoDevice());
        assertNull(message.getFingerprint());
    }

    @Test
    public void undecryptableOfferMakesOneRow() throws Exception {
        ended("s1", "notForDevice");
        ended("s1", "notForDevice");
        ended("s2", "failed");
        final List<Message> messages = new ArrayList<>();
        conversation().populateWithMessages(messages);
        assertEquals(2, messages.size());
        final Message notForDevice = message("s1");
        assertEquals(Message.ENCRYPTION_AXOLOTL_NOT_FOR_THIS_DEVICE, notForDevice.getEncryption());
        assertEquals(Message.STATUS_RECEIVED, notForDevice.getStatus());
        assertEquals("", notForDevice.getBody());
        assertFalse(notForDevice.isRead());
        assertEquals(Message.ENCRYPTION_AXOLOTL_FAILED, message("s2").getEncryption());
        assertEquals(2, rows().size());
        assertEquals(0, alerts.pushed);
    }

    @Test
    public void unknownOfferEndedMakesNoRow() throws Exception {
        ended("s1", "decline");
        assertTrue(Rig.log().contains("event=glue_file_offer_unknown"));
        assertNull(rig.service.find(rig.account, BOB));
    }
}
