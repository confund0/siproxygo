package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.siproxygo.R;
import com.siproxygo.crypto.axolotl.FingerprintStatus;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.OnKeyStatusUpdated;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class OmemoHandlerTest {

    private static final Jid BOB = Jid.of("bob@example.org");
    private static final String TWO =
            "[{\"id\":7,\"fingerprint\":\"aabbccdd 00112233\",\"trust\":\"verified\",\"active\":true},"
                    + "{\"id\":9,\"fingerprint\":\"ffeeddcc 44556677\",\"trust\":\"undecided\","
                    + "\"active\":false,\"label\":\"Gajim on laptop\",\"lastSeen\":1767225600000}]";

    private Rig rig;
    private XmppConnectionService.OnShowErrorToast toastListener;
    private XmppConnectionService.OnAccountUpdate accountListener;
    private OnKeyStatusUpdated keyStatusListener;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
    }

    private OmemoHandler omemo() {
        return rig.connection.omemo();
    }

    @Test
    public void devicesEventFillsCache() throws Exception {
        rig.emit("devices", "{\"jid\":\"bob@example.org\",\"devices\":" + TWO + "}");
        final var devices = omemo().devices(BOB);
        assertEquals(2, devices.size());
        assertEquals(
                new OmemoHandler.Device(7, "05aabbccdd00112233", "verified", true, "", 0),
                devices.get(7));
        assertEquals(
                new OmemoHandler.Device(
                        9,
                        "05ffeeddcc44556677",
                        "undecided",
                        false,
                        "Gajim on laptop",
                        1767225600000L),
                devices.get(9));
    }

    @Test
    public void devicesResultFillsCache() throws Exception {
        final int from = rig.glue().calls.size();
        rig.account.getAxolotlService().fetchDeviceIds(Jid.of("bob@example.org/phone"));
        rig.drain();
        assertEquals(List.of("devices bob@example.org"), rig.callsAfter(from));
        rig.emit(
                "result", "{\"id\":\"req-" + from + "\",\"op\":\"Devices\",\"value\":" + TWO + "}");
        assertEquals(2, omemo().devices(BOB).size());
    }

    @Test
    public void setTrustCallsGlueAndUpdatesCacheOnSuccess() throws Exception {
        rig.emit("devices", "{\"jid\":\"bob@example.org\",\"devices\":" + TWO + "}");
        final int from = rig.glue().calls.size();
        rig.account
                .getAxolotlService()
                .setFingerprintTrust("05ffeeddcc44556677", FingerprintStatus.createActive(true));
        rig.drain();
        assertEquals(List.of("setTrust bob@example.org 9 trusted"), rig.callsAfter(from));
        assertEquals("undecided", omemo().devices(BOB).get(9).trust());
        rig.emit("result", "{\"id\":\"req-" + from + "\",\"op\":\"SetTrust\"}");
        assertEquals("trusted", omemo().devices(BOB).get(9).trust());
        assertEquals("Gajim on laptop", omemo().devices(BOB).get(9).label());
        assertEquals(1767225600000L, omemo().devices(BOB).get(9).lastSeen());
        assertTrue(rig.account.getAxolotlService().getFingerprintTrust("05ffeeddcc44556677").isTrusted());
    }

    @Test
    public void failedOrUnknownTrustChangeShowsToast() throws Exception {
        rig.emit("devices", "{\"jid\":\"bob@example.org\",\"devices\":" + TWO + "}");
        final List<Integer> toasts = new java.util.ArrayList<>();
        toastListener = toasts::add;
        final AtomicInteger accountUi = new AtomicInteger();
        accountListener = accountUi::incrementAndGet;
        rig.service.setOnShowErrorToastListener(toastListener);
        rig.service.setOnAccountListChangedListener(accountListener);
        final int from = rig.glue().calls.size();
        final var service = rig.account.getAxolotlService();
        service.setFingerprintTrust("05ffeeddcc44556677", FingerprintStatus.createActive(false));
        rig.drain();
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"SetTrust\",\"error\":{\"code\":\"notConnected\",\"text\":\"not connected\"}}");
        assertEquals("undecided", omemo().devices(BOB).get(9).trust());
        assertEquals(List.of(R.string.error_trustkeys_title), toasts);
        assertEquals(1, accountUi.get());
        service.setFingerprintTrust("05unknown", FingerprintStatus.createActive(false));
        assertEquals(from + 1, rig.glue().calls.size());
        assertEquals(List.of(R.string.error_trustkeys_title, R.string.error_trustkeys_title), toasts);
        assertEquals(2, accountUi.get());
        rig.service.removeOnShowErrorToastListener(toastListener);
        rig.service.removeOnAccountListChangedListener(accountListener);
    }

    @Test
    public void offAndVerifiedChoicesSendTheirWords() throws Exception {
        rig.emit("devices", "{\"jid\":\"bob@example.org\",\"devices\":" + TWO + "}");
        final int from = rig.glue().calls.size();
        final var service = rig.account.getAxolotlService();
        service.setFingerprintTrust(
                "05aabbccdd00112233",
                FingerprintStatus.of(FingerprintStatus.Trust.UNTRUSTED, true));
        service.setFingerprintTrust(
                "05ffeeddcc44556677",
                FingerprintStatus.of(FingerprintStatus.Trust.VERIFIED, true));
        rig.drain();
        assertEquals(
                List.of(
                        "setTrust bob@example.org 7 untrusted",
                        "setTrust bob@example.org 9 verified"),
                rig.callsAfter(from));
    }

    @Test
    public void clearOtherDevicesCallsGlueAndReportsError() throws Exception {
        final int from = rig.glue().calls.size();
        final var errors = new java.util.ArrayList<String>();
        rig.account
                .getAxolotlService()
                .clearOtherDevices(result -> errors.add(result.error().shortText()));
        rig.drain();
        assertEquals(List.of("clearOtherDevices"), rig.callsAfter(from));
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"ClearOtherDevices\",\"error\":{\"code\":\"net\",\"text\":\"boom\"}}");
        assertEquals(List.of("net: boom"), errors);
    }

    @Test
    public void fingerprintTrustReadsCache() throws Exception {
        rig.emit("devices", "{\"jid\":\"bob@example.org\",\"devices\":" + TWO + "}");
        final var service = rig.account.getAxolotlService();
        assertTrue(service.getFingerprintTrust("05aabbccdd00112233").isVerified());
        assertFalse(service.getFingerprintTrust("05ffeeddcc44556677").isActive());
        assertNull(service.getFingerprintTrust("05unknown"));
    }

    @Test
    public void ownFingerprintAndDeviceIdComeFromGlue() throws Exception {
        rig.glue().ownFingerprint = "01234567 89abcdef";
        rig.glue().ownDeviceId = 4242;
        final var service = rig.account.getAxolotlService();
        assertEquals("050123456789abcdef", service.getOwnFingerprint());
        assertEquals(4242, service.getOwnDeviceId());
        rig.glue().ownFingerprint = "";
        assertNull(service.getOwnFingerprint());
    }

    private static final String BOB_UNDECIDED =
            "{\"jid\":\"bob@example.org\",\"devices\":["
                    + "{\"id\":9,\"fingerprint\":\"ffeeddcc44556677\",\"trust\":\"undecided\",\"active\":true},"
                    + "{\"id\":11,\"fingerprint\":\"11112222\",\"trust\":\"undecided\",\"active\":true}]}";

    private void ok(final int call) throws Exception {
        rig.emit("result", "{\"id\":\"req-" + call + "\"}");
    }

    @Test
    public void undecidedDeviceOpensTrustKeysButSendGoesOut() throws Exception {
        rig.emit("devices", BOB_UNDECIDED);
        final var service = rig.account.getAxolotlService();
        assertTrue(service.hasUndecided(List.of(BOB)));
        assertEquals(
                Set.of("05ffeeddcc44556677", "0511112222"),
                service.getFingerprintsWithTrust(FingerprintStatus.createActiveUndecided(), BOB));
        assertTrue(service.anyTargetHasNoTrustedKeys(List.of(BOB)));
        final Conversation conversation =
                rig.service.findOrCreateConversation(rig.account, BOB, false, false);
        final Message message = new Message(conversation, "secret", Message.ENCRYPTION_AXOLOTL);
        rig.service.sendMessage(message);
        rig.drain();
        final var calls = rig.glue().calls;
        assertEquals(
                "sendEncrypted bob@example.org secret {\"id\":\"" + message.getUuid() + "\"}",
                calls.get(calls.size() - 1));
    }

    @Test
    public void saveSetsTrustAndTrustKeysListFollows() throws Exception {
        rig.emit("devices", BOB_UNDECIDED);
        final var service = rig.account.getAxolotlService();
        final int from = rig.glue().calls.size();
        final Map<String, Boolean> checked = new LinkedHashMap<>();
        checked.put("05ffeeddcc44556677", true);
        checked.put("0511112222", false);
        service.commitTrusts(checked);
        rig.drain();
        assertEquals(
                List.of("setTrust bob@example.org 9 trusted", "setTrust bob@example.org 11 untrusted"),
                rig.callsAfter(from));
        ok(from);
        ok(from + 1);
        assertEquals("trusted", omemo().devices(BOB).get(9).trust());
        assertEquals("untrusted", omemo().devices(BOB).get(11).trust());
        assertTrue(
                service.getFingerprintsWithTrust(FingerprintStatus.createActiveUndecided(), BOB)
                        .isEmpty());
        emitOwnDeviceOnly();
        assertFalse(service.hasUndecided(List.of(BOB)));
        assertEquals(1, service.getNumTrustedKeys(BOB));
        assertFalse(service.anyTargetHasNoTrustedKeys(List.of(BOB)));
    }

    private void emitOwnDeviceOnly() throws Exception {
        rig.glue().ownDeviceId = 5;
        rig.emit(
                "devices",
                "{\"jid\":\"alice@example.org\",\"devices\":["
                        + "{\"id\":5,\"fingerprint\":\"55\",\"trust\":\"trusted\",\"active\":true}]}");
    }

    @Test
    public void noDeviceListYetOpensTrustKeys() throws Exception {
        emitOwnDeviceOnly();
        assertTrue(rig.account.getAxolotlService().hasUndecided(List.of(BOB)));
    }

    @Test
    public void unfetchedKeyOpensTrustKeys() throws Exception {
        emitOwnDeviceOnly();
        rig.emit(
                "devices",
                "{\"jid\":\"bob@example.org\",\"devices\":["
                        + "{\"id\":9,\"fingerprint\":\"\",\"trust\":\"undecided\",\"active\":true}]}");
        assertTrue(rig.account.getAxolotlService().hasUndecided(List.of(BOB)));
    }

    @Test
    public void keyStillMissingAfterFetchDoesNotReopenTrustKeys() throws Exception {
        emitOwnDeviceOnly();
        final int from = rig.glue().calls.size();
        rig.account.getAxolotlService().fetchDeviceIds(BOB);
        rig.drain();
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"value\":[{\"id\":7,\"fingerprint\":\"aabb\",\"trust\":\"trusted\","
                        + "\"active\":true},{\"id\":9,\"fingerprint\":\"\",\"trust\":\"undecided\","
                        + "\"active\":true}]}");
        assertFalse(rig.account.getAxolotlService().hasUndecided(List.of(BOB)));
        rig.emit(
                "devices",
                "{\"jid\":\"bob@example.org\",\"devices\":["
                        + "{\"id\":7,\"fingerprint\":\"aabb\",\"trust\":\"trusted\",\"active\":true},"
                        + "{\"id\":12,\"fingerprint\":\"\",\"trust\":\"undecided\",\"active\":true}]}");
        assertTrue(rig.account.getAxolotlService().hasUndecided(List.of(BOB)));
    }

    private List<Boolean> fetchBeforeSend(final String bobResult) throws Exception {
        emitOwnDeviceOnly();
        final var service = rig.account.getAxolotlService();
        assertTrue(service.hasUndecided(List.of(BOB)));
        assertFalse(service.hasUndecidedKey(List.of(BOB)));
        final List<Boolean> open = new java.util.ArrayList<>();
        final int from = rig.glue().calls.size();
        service.fetchBeforeSend(List.of(BOB), open::add);
        rig.drain();
        assertEquals(
                List.of("devices alice@example.org", "devices bob@example.org"),
                rig.callsAfter(from));
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"value\":[{\"id\":5,\"fingerprint\":\"55\",\"trust\":\"trusted\","
                        + "\"active\":true}]}");
        assertTrue(open.isEmpty());
        rig.emit("result", "{\"id\":\"req-" + (from + 1) + "\"," + bobResult + "}");
        return open;
    }

    @Test
    public void fetchBeforeSendWithDecidedKeysSends() throws Exception {
        assertEquals(
                List.of(false),
                fetchBeforeSend(
                        "\"value\":[{\"id\":7,\"fingerprint\":\"aabb\",\"trust\":\"trusted\","
                                + "\"active\":true}]"));
    }

    @Test
    public void fetchBeforeSendWithUndecidedKeyOpensTrustKeys() throws Exception {
        assertEquals(
                List.of(true),
                fetchBeforeSend(
                        "\"value\":[{\"id\":7,\"fingerprint\":\"aabb\",\"trust\":\"undecided\","
                                + "\"active\":true}]"));
    }

    @Test
    public void fetchBeforeSendFailedOpensTrustKeys() throws Exception {
        assertEquals(
                List.of(true),
                fetchBeforeSend(
                        "\"op\":\"Devices\",\"error\":{\"code\":\"net\",\"text\":\"boom\"}"));
    }

    private static final String FP =
            "ffeeddcc44556677ffeeddcc44556677ffeeddcc44556677ffeeddcc44556677";

    private List<OmemoHandler.Verify> verify(
            final Jid jid, final List<ChatAddress.OmemoKey> keys) throws Exception {
        final List<OmemoHandler.Verify> outcomes = new java.util.ArrayList<>();
        rig.service.verifyFingerprints(rig.account, jid, keys, outcomes::add);
        rig.drain();
        return outcomes;
    }

    @Test
    public void scannedFingerprintGoesToGlueWithDeviceId() throws Exception {
        final int from = rig.glue().calls.size();
        final var outcomes = verify(BOB, List.of(new ChatAddress.OmemoKey(9, FP)));
        assertEquals(List.of("verifyFingerprint bob@example.org 9 " + FP), rig.callsAfter(from));
        assertTrue(outcomes.isEmpty());
        rig.emit("result", "{\"id\":\"req-" + from + "\",\"value\":\"verified\"}");
        assertEquals(List.of(OmemoHandler.Verify.VERIFIED), outcomes);
    }

    @Test
    public void ownListLeavesOurDeviceOut() throws Exception {
        rig.glue().ownDeviceId = 5;
        rig.emit(
                "devices",
                "{\"jid\":\"alice@example.org\",\"devices\":["
                        + "{\"id\":5,\"fingerprint\":\"55\",\"trust\":\"undecided\",\"active\":true},"
                        + "{\"id\":6,\"fingerprint\":\"66\",\"trust\":\"undecided\",\"active\":true}]}");
        final var service = rig.account.getAxolotlService();
        assertEquals(
                Set.of("0566"),
                service.getFingerprintsWithTrust(
                        FingerprintStatus.createActiveUndecided(), rig.account.getJid()));
        assertTrue(service.hasUndecided(List.of()));
    }

    @Test
    public void ownScanGoesToOwnJid() throws Exception {
        final int from = rig.glue().calls.size();
        final var outcomes = verify(rig.account.getJid(), List.of(new ChatAddress.OmemoKey(6, FP)));
        assertEquals(
                List.of("verifyFingerprint alice@example.org 6 " + FP), rig.callsAfter(from));
        rig.emit("result", "{\"id\":\"req-" + from + "\",\"value\":\"pending\"}");
        assertEquals(List.of(OmemoHandler.Verify.PENDING), outcomes);
    }

    @Test
    public void verifyResultMapping() throws Exception {
        final String[] results = {
            "\"value\":\"verified\"",
            "\"value\":\"pending\"",
            "\"error\":{\"code\":\"fingerprintMismatch\",\"text\":\"x\"}",
            "\"error\":{\"code\":\"invalidArgument\",\"text\":\"x\"}"
        };
        final List<OmemoHandler.Verify> want =
                List.of(
                        OmemoHandler.Verify.VERIFIED,
                        OmemoHandler.Verify.PENDING,
                        OmemoHandler.Verify.MISMATCH,
                        OmemoHandler.Verify.FAILED);
        for (int i = 0; i < results.length; i++) {
            final int from = rig.glue().calls.size();
            final var outcomes = verify(BOB, List.of(new ChatAddress.OmemoKey(9, FP)));
            rig.emit("result", "{\"id\":\"req-" + from + "\"," + results[i] + "}");
            assertEquals(results[i], List.of(want.get(i)), outcomes);
        }
    }

    @Test
    public void severalKeysGiveOneOutcomeMismatchFirst() throws Exception {
        final int from = rig.glue().calls.size();
        final var outcomes =
                verify(
                        BOB,
                        List.of(
                                new ChatAddress.OmemoKey(9, FP),
                                new ChatAddress.OmemoKey(11, FP),
                                new ChatAddress.OmemoKey(12, FP)));
        assertEquals(3, rig.callsAfter(from).size());
        rig.emit("result", "{\"id\":\"req-" + from + "\",\"value\":\"verified\"}");
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + (from + 1)
                        + "\",\"error\":{\"code\":\"fingerprintMismatch\",\"text\":\"x\"}}");
        assertTrue(outcomes.isEmpty());
        rig.emit("result", "{\"id\":\"req-" + (from + 2) + "\",\"value\":\"pending\"}");
        assertEquals(List.of(OmemoHandler.Verify.MISMATCH), outcomes);
    }

    @Test
    public void keyWithoutDeviceIdIsSkipped() throws Exception {
        final int from = rig.glue().calls.size();
        final var outcomes = verify(BOB, List.of(new ChatAddress.OmemoKey(0, FP)));
        assertTrue(rig.callsAfter(from).isEmpty());
        assertEquals(List.of(OmemoHandler.Verify.FAILED), outcomes);
        final var mixed =
                verify(
                        BOB,
                        List.of(
                                new ChatAddress.OmemoKey(0, FP),
                                new ChatAddress.OmemoKey(1L << 31, FP),
                                new ChatAddress.OmemoKey(9, FP)));
        assertEquals(List.of("verifyFingerprint bob@example.org 9 " + FP), rig.callsAfter(from));
        rig.emit("result", "{\"id\":\"req-" + from + "\",\"value\":\"verified\"}");
        assertEquals(List.of(OmemoHandler.Verify.VERIFIED), mixed);
    }

    @Test
    public void keyMismatchShowsWarningAndRefreshesTrustUi() throws Exception {
        final List<Integer> toasts = new java.util.ArrayList<>();
        toastListener = toasts::add;
        final AtomicInteger fired = new AtomicInteger();
        keyStatusListener = report -> fired.incrementAndGet();
        rig.service.setOnShowErrorToastListener(toastListener);
        rig.service.setOnKeyStatusUpdatedListener(keyStatusListener);
        rig.emit("keyMismatch", "{\"jid\":\"bob@example.org\",\"device\":9}");
        assertEquals(List.of(R.string.omemo_key_mismatch), toasts);
        assertEquals(1, fired.get());
        rig.service.removeOnShowErrorToastListener(toastListener);
        rig.service.removeOnNewKeysAvailableListener(keyStatusListener);
    }

    @Test
    public void fetchStateDrivesTrustKeysView() throws Exception {
        final AtomicInteger fired = new AtomicInteger();
        keyStatusListener = report -> fired.incrementAndGet();
        rig.service.setOnKeyStatusUpdatedListener(keyStatusListener);
        final var service = rig.account.getAxolotlService();
        final int from = rig.glue().calls.size();
        service.fetchDeviceIds(BOB);
        assertTrue(service.hasPendingKeyFetches(List.of(BOB)));
        rig.drain();
        rig.emit(
                "result",
                "{\"id\":\"req-" + from + "\",\"error\":{\"code\":\"timeout\",\"text\":\"timeout\"}}");
        assertFalse(service.hasPendingKeyFetches(List.of(BOB)));
        assertTrue(service.hasErrorFetchingDeviceList(List.of(BOB)));
        assertEquals(1, fired.get());
        service.fetchDeviceIds(BOB);
        rig.drain();
        rig.emit("result", "{\"id\":\"req-" + (from + 1) + "\",\"value\":[]}");
        assertFalse(service.hasErrorFetchingDeviceList(List.of(BOB)));
        assertEquals(2, fired.get());
        rig.service.removeOnNewKeysAvailableListener(keyStatusListener);
    }

    @Test
    public void badgeReadsTrustNowElseTheMessageTrust() throws Exception {
        final var service = rig.account.getAxolotlService();
        final Conversation conversation =
                rig.service.findOrCreateConversation(rig.account, BOB, false, false);
        final Message message = new Message(conversation, "x", Message.ENCRYPTION_AXOLOTL);
        message.setOmemo(9, Message.OMEMO_VERIFIED);
        assertTrue(service.isVerified(message));
        message.setOmemo(9, 1);
        assertFalse(service.isVerified(message));
        rig.emit("devices", "{\"jid\":\"bob@example.org\",\"devices\":" + TWO + "}");
        message.setFingerprint("05aabbccdd00112233");
        assertTrue(service.isVerified(message));
        message.setFingerprint("05ffeeddcc44556677");
        message.setOmemo(9, Message.OMEMO_VERIFIED);
        assertFalse(service.isVerified(message));
    }
}
