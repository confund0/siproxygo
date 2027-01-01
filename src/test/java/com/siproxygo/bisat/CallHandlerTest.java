package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.NotificationManager;
import android.content.Intent;
import android.telecom.Connection;
import com.siproxygo.Config;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Contact;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.entities.RtpSessionStatus;
import com.siproxygo.services.CallIntegration;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.ui.RtpSessionActivity;
import com.siproxygo.utils.PermissionUtils;
import com.siproxygo.xml.Namespace;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.jingle.AbstractJingleConnection.State;
import com.siproxygo.xmpp.jingle.ContentAddition;
import com.siproxygo.xmpp.jingle.JingleRtpConnection;
import com.siproxygo.xmpp.jingle.Media;
import com.siproxygo.xmpp.jingle.RtpEndUserState;
import com.siproxygo.xmpp.jingle.WebRTCWrapper;
import com.siproxygo.xmpp.manager.DiscoManager;
import com.siproxygo.xmpp.manager.JingleManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowLog;
import org.webrtc.IceCandidate;
import org.webrtc.PeerConnection;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class CallHandlerTest {

    private static final Jid BOB = Jid.of("bob@example.org/phone");
    private static final String INCOMING =
            "{\"sid\":\"s1\",\"from\":\"bob@example.org/phone\",\"media\":[\"audio\"],\"delay\":0}";

    private Rig rig;
    private Updates rtpUpdateListener;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        final Contact bob = rig.account.getRoster().getContact(BOB);
        bob.setOption(Contact.Options.IN_ROSTER);
    }

    private JingleManager manager() {
        return rig.connection.getManager(JingleManager.class);
    }

    private JingleRtpConnection ringing() throws Exception {
        rig.emit("callIncoming", INCOMING);
        final var rtp = manager().findRtpConnection("s1");
        assertNotNull(rtp);
        return rtp;
    }

    private void onExecutor(final Runnable task) throws InterruptedException {
        rig.connection.post(task);
        rig.drain();
        rig.drain();
    }

    private Message row() {
        final Conversation conversation =
                rig.service.find(rig.account, BOB.asBareJid());
        return conversation == null
                ? null
                : conversation.findRtpSession("s1", Message.STATUS_RECEIVED);
    }

    private static boolean successful(final Message message) {
        return RtpSessionStatus.of(message.getBody()).successful;
    }

    @Test
    public void callIncomingRingsAndSendsRinging() throws Exception {
        final int from = rig.glue().calls.size();
        final var rtp = ringing();
        assertEquals(State.PROPOSED, rtp.getState());
        assertEquals(BOB, rtp.getWith());
        assertEquals(List.of("ringingCall s1"), rig.callsAfter(from));
    }

    @Test
    public void callIncomingDroppedWhenCallsOff() throws Exception {
        rig.account.setCalls(false);
        final int from = rig.glue().calls.size();
        rig.emit("callIncoming", INCOMING);
        assertNull(manager().findRtpConnection("s1"));
        assertEquals(List.of(), rig.callsAfter(from));
    }

    @Test
    public void callIncomingKeptWhenCallsOn() throws Exception {
        rig.account.setCalls(true);
        final var rtp = ringing();
        assertEquals(State.PROPOSED, rtp.getState());
    }

    @Test
    public void callIncomingTwiceRingsOnce() throws Exception {
        final int from = rig.glue().calls.size();
        final var rtp = ringing();
        rig.emit("callIncoming", INCOMING);
        assertTrue(rtp == manager().findRtpConnection("s1"));
        assertEquals(List.of("ringingCall s1"), rig.callsAfter(from));
    }

    private static final String REPLACING =
            "{\"sid\":\"s1\",\"from\":\"bob@example.org/phone\",\"media\":[\"audio\"],\"delay\":0,"
                    + "\"replaces\":\"s0\"}";

    private void grantCallPermissions() {
        Shadows.shadowOf(rig.app)
                .grantPermissions(PermissionUtils.rtpPermissions(false).toArray(new String[0]));
    }

    @Test
    public void replacingCallAfterLostTieBreakIsAcceptedAtOnce() throws Exception {
        grantCallPermissions();
        final var proposal = proposed();
        proposalEnded(proposal, "expired");
        final int from = rig.glue().calls.size();
        rig.emit(
                "callIncoming",
                "{\"sid\":\"s1\",\"from\":\"bob@example.org/phone\",\"media\":[\"audio\"],"
                        + "\"delay\":0,\"replaces\":\""
                        + proposal.sessionId
                        + "\"}");
        final var rtp = manager().findRtpConnection("s1");
        assertNotNull(rtp);
        assertEquals(State.PROCEED, rtp.getState());
        assertEquals(List.of("acceptCall s1"), rig.callsAfter(from));
        final Intent screen = Shadows.shadowOf(rig.app).getNextStartedActivity();
        assertNotNull(screen);
        assertEquals(Intent.ACTION_VIEW, screen.getAction());
        assertEquals("s1", screen.getStringExtra(RtpSessionActivity.EXTRA_SESSION_ID));
    }

    private int notifications() {
        return Shadows.shadowOf(rig.app.getSystemService(NotificationManager.class)).size();
    }

    @Test
    public void telecomShowsNoIncomingCallUiForAnAcceptedCall() throws Exception {
        grantCallPermissions();
        Shadows.shadowOf(rig.app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        rig.emit("callIncoming", REPLACING);
        final var rtp = manager().findRtpConnection("s1");
        assertEquals(State.PROCEED, rtp.getState());
        final int before = notifications();
        rtp.onCallIntegrationShowIncomingCallUi();
        assertEquals(before, notifications());
    }

    @Test
    public void callWithoutReplacesRingsWithPermissions() throws Exception {
        grantCallPermissions();
        final int from = rig.glue().calls.size();
        final var rtp = ringing();
        assertEquals(State.PROPOSED, rtp.getState());
        assertEquals(List.of("ringingCall s1"), rig.callsAfter(from));
    }

    @Test
    public void replacingCallWithoutMicPermissionRings() throws Exception {
        final int from = rig.glue().calls.size();
        rig.emit("callIncoming", REPLACING);
        final var rtp = manager().findRtpConnection("s1");
        assertNotNull(rtp);
        assertEquals(State.PROPOSED, rtp.getState());
        assertEquals(List.of("ringingCall s1"), rig.callsAfter(from));
    }

    @Test
    public void replacingCallWhileBusyIsAccepted() throws Exception {
        grantCallPermissions();
        rig.emit("callIncoming", INCOMING.replace("s1", "s0"));
        assertNotNull(manager().findRtpConnection("s0"));
        assertTrue(JingleManager.isBusy(List.of(rig.account)));
        final int from = rig.glue().calls.size();
        rig.emit("callIncoming", REPLACING);
        final var rtp = manager().findRtpConnection("s1");
        assertNotNull(rtp);
        assertEquals(State.PROCEED, rtp.getState());
        assertEquals(List.of("acceptCall s1"), rig.callsAfter(from));
    }

    @Test
    public void acceptSendsAcceptCallThenOfferAsksIceServers() throws Exception {
        final var rtp = ringing();
        final int from = rig.glue().calls.size();
        onExecutor(rtp::acceptCall);
        assertEquals(State.PROCEED, rtp.getState());
        assertEquals(List.of("acceptCall s1"), rig.callsAfter(from));
        rig.emit("callOffer", "{\"sid\":\"s1\",\"from\":\"bob@example.org/phone\",\"sdp\":\"v=0\"}");
        assertEquals(State.SESSION_INITIALIZED_PRE_APPROVED, rtp.getState());
        assertEquals(List.of("acceptCall s1", "iceServers"), rig.callsAfter(from));
    }

    @Test
    public void failedAcceptCallEndsTheCall() throws Exception {
        final var rtp = ringing();
        final int from = rig.glue().calls.size();
        onExecutor(rtp::acceptCall);
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"AcceptCall\",\"error\":{\"code\":\"callState\",\"text\":\"call state\"},"
                        + "\"value\":\"\"}");
        assertEquals(State.TERMINATED_APPLICATION_FAILURE, rtp.getState());
        assertEquals(List.of("acceptCall s1", "endCall s1 failed-application"), rig.callsAfter(from));
        assertNull(manager().findRtpConnection("s1"));
        assertFalse(successful(row()));
    }

    @Test
    public void offerBeforeAcceptWaitsForTheAccept() throws Exception {
        final var rtp = ringing();
        rig.emit("callOffer", "{\"sid\":\"s1\",\"from\":\"bob@example.org/phone\",\"sdp\":\"v=0\"}");
        assertEquals(State.PROPOSED, rtp.getState());
        final int from = rig.glue().calls.size();
        onExecutor(rtp::acceptCall);
        assertEquals(State.SESSION_INITIALIZED_PRE_APPROVED, rtp.getState());
        assertEquals(List.of("acceptCall s1", "iceServers"), rig.callsAfter(from));
    }

    @Test
    public void rejectEndsWithDeclineAndWritesMissedRow() throws Exception {
        final var rtp = ringing();
        final int from = rig.glue().calls.size();
        onExecutor(rtp::rejectCall);
        assertEquals(State.REJECTED, rtp.getState());
        assertEquals(List.of("endCall s1 decline"), rig.callsAfter(from));
        assertNull(manager().findRtpConnection("s1"));
        assertFalse(successful(row()));
    }

    @Test
    public void hangUpAfterAcceptEndsWithDecline() throws Exception {
        final var rtp = ringing();
        onExecutor(rtp::acceptCall);
        final int from = rig.glue().calls.size();
        onExecutor(rtp::endCall);
        assertEquals(State.REJECTED_RACED, rtp.getState());
        assertEquals(List.of("endCall s1 decline"), rig.callsAfter(from));
    }

    @Test
    public void hangUpAfterOfferEndsWithSuccess() throws Exception {
        final var rtp = ringing();
        onExecutor(rtp::acceptCall);
        rig.emit("callOffer", "{\"sid\":\"s1\",\"from\":\"bob@example.org/phone\",\"sdp\":\"v=0\"}");
        final int from = rig.glue().calls.size();
        onExecutor(rtp::endCall);
        assertEquals(State.TERMINATED_SUCCESS, rtp.getState());
        assertEquals(List.of("endCall s1 success"), rig.callsAfter(from));
        assertNull(manager().findRtpConnection("s1"));
    }

    private JingleRtpConnection offered() throws Exception {
        final var rtp = ringing();
        onExecutor(rtp::acceptCall);
        rig.emit("callOffer", "{\"sid\":\"s1\",\"from\":\"bob@example.org/phone\",\"sdp\":\"v=0\"}");
        return rtp;
    }

    private void ended(final String reason) throws InterruptedException {
        rig.emit("callEnded", "{\"sid\":\"s1\",\"reason\":\"" + reason + "\",\"elsewhere\":false}");
    }

    @Test
    public void callEndedWithNoReasonWhileRingingIsAMissedCall() throws Exception {
        final var rtp = ringing();
        ended("");
        assertEquals(State.RETRACTED, rtp.getState());
        assertFalse(successful(row()));
    }

    @Test
    public void connectivityErrorWhileRingingWritesNoRow() throws Exception {
        final var rtp = ringing();
        ended("connectivity-error");
        assertEquals(State.TERMINATED_CONNECTIVITY_ERROR, rtp.getState());
        assertNull(row());
        assertNull(manager().findRtpConnection("s1"));
    }

    @Test
    public void callersConnectivityErrorWhileRingingIsAMissedCall() throws Exception {
        final var rtp = ringing();
        rig.emit(
                "callEnded",
                "{\"sid\":\"s1\",\"reason\":\"connectivity-error\",\"by\":\"peer\","
                        + "\"elsewhere\":false}");
        assertEquals(State.RETRACTED, rtp.getState());
        assertFalse(row().isRead());
    }

    @Test
    public void connectivityErrorAfterAcceptWritesNoRow() throws Exception {
        final var rtp = ringing();
        onExecutor(rtp::acceptCall);
        ended("connectivity-error");
        assertEquals(State.TERMINATED_CONNECTIVITY_ERROR, rtp.getState());
        assertNull(row());
    }

    @Test
    public void securityErrorAfterAcceptWritesAMissedRow() throws Exception {
        final var rtp = ringing();
        onExecutor(rtp::acceptCall);
        ended("security-error");
        assertEquals(State.TERMINATED_SECURITY_ERROR, rtp.getState());
        assertFalse(successful(row()));
    }

    @Test
    public void failedApplicationWhileRingingWritesAMissedRow() throws Exception {
        final var rtp = ringing();
        ended("failed-application");
        assertEquals(State.TERMINATED_APPLICATION_FAILURE, rtp.getState());
        assertFalse(successful(row()));
    }

    @Test
    public void busyCallTakenElsewhereBecomesSuccessful() throws Exception {
        rig.emit(
                "callIncoming",
                "{\"sid\":\"s0\",\"from\":\"carol@example.org/pc\",\"media\":[\"audio\"],"
                        + "\"delay\":0}");
        rig.emit("callIncoming", INCOMING);
        assertNull(manager().findRtpConnection("s1"));
        assertFalse(successful(row()));
        rig.emit("callEnded", "{\"sid\":\"s1\",\"reason\":\"success\",\"elsewhere\":true}");
        assertTrue(successful(row()));
    }

    @Test
    public void busyCallSentTwiceWritesOneRow() throws Exception {
        rig.emit(
                "callIncoming",
                "{\"sid\":\"s0\",\"from\":\"carol@example.org/pc\",\"media\":[\"audio\"],"
                        + "\"delay\":0}");
        rig.emit("callIncoming", INCOMING);
        rig.emit("callIncoming", INCOMING);
        assertNull(manager().findRtpConnection("s1"));
        assertEquals(1, rig.service.find(rig.account, BOB.asBareJid()).countMessages());
    }

    @Test
    public void callCandidateReachesWebRtcOnlyAfterTheAnswer() throws Exception {
        final var rtp = offered();
        final String candidate =
                "{\"sid\":\"s1\",\"candidate\":{\"candidate\":\"candidate:1 1 udp 2122260223"
                        + " 10.0.0.2 4000 typ host\",\"mid\":\"audio\",\"mLineIndex\":1,"
                        + "\"ufrag\":\"\"}}";
        final String received = "received candidate: audio:1:candidate:1 1 udp 2122260223";
        rig.emit("callCandidate", candidate);
        assertFalse(logged(received));
        onExecutor(() -> rtp.transitionOrThrow(State.SESSION_ACCEPTED));
        rig.emit("callCandidate", candidate);
        assertTrue(logged(received));
    }

    private static boolean logged(final String text) {
        return loggedBy(Config.LOGTAG, text);
    }

    private static boolean loggedBy(final String tag, final String text) {
        for (final var item : ShadowLog.getLogsForTag(tag)) {
            if (item.msg.contains(text)) {
                return true;
            }
        }
        return false;
    }

    @Test
    public void callEndedWhileRingingIsAMissedCall() throws Exception {
        final var rtp = ringing();
        rig.emit("callEnded", "{\"sid\":\"s1\",\"reason\":\"cancel\",\"elsewhere\":false}");
        assertEquals(State.RETRACTED, rtp.getState());
        assertNull(manager().findRtpConnection("s1"));
        final Message row = row();
        assertFalse(successful(row));
        assertFalse(row.isRead());
        assertFalse(row.isCarbon());
    }

    @Test
    public void callEndedAfterOfferMapsTheReason() throws Exception {
        final var rtp = ringing();
        onExecutor(rtp::acceptCall);
        rig.emit("callOffer", "{\"sid\":\"s1\",\"from\":\"bob@example.org/phone\",\"sdp\":\"v=0\"}");
        rig.emit("callEnded", "{\"sid\":\"s1\",\"reason\":\"decline\",\"elsewhere\":false}");
        assertEquals(State.TERMINATED_DECLINED_OR_BUSY, rtp.getState());
        assertNull(manager().findRtpConnection("s1"));
    }

    @Test
    public void callEndedElsewhereSuccessIsAcceptedOnOtherDevice() throws Exception {
        final var rtp = ringing();
        rig.emit("callEnded", "{\"sid\":\"s1\",\"reason\":\"success\",\"elsewhere\":true}");
        assertEquals(State.ACCEPTED, rtp.getState());
        final Message row = row();
        assertTrue(successful(row));
        assertTrue(row.isCarbon());
    }

    @Test
    public void callEndedElsewhereRejectIsRejectedOnOtherDevice() throws Exception {
        final var rtp = ringing();
        rig.emit("callEnded", "{\"sid\":\"s1\",\"reason\":\"busy\",\"elsewhere\":true}");
        assertEquals(State.REJECTED, rtp.getState());
        final Message row = row();
        assertFalse(successful(row));
        assertTrue(row.isCarbon());
    }

    @Test
    public void callEndedOfUnknownSidChangesNothing() throws Exception {
        rig.emit("callEnded", "{\"sid\":\"s9\",\"reason\":\"cancel\",\"elsewhere\":false}");
        assertNull(manager().findRtpConnection("s9"));
    }

    @Test
    public void callMissedWritesOneUnreadRowAtItsDelay() throws Exception {
        final String missed =
                "{\"sid\":\"s1\",\"from\":\"bob@example.org/phone\",\"media\":[\"audio\"],"
                        + "\"delay\":1700000000000,\"reason\":\"cancel\",\"elsewhere\":false}";
        rig.emit("callMissed", missed);
        rig.emit("callMissed", missed);
        final Message row = row();
        assertEquals(1700000000000L, row.getTimeSent());
        assertFalse(successful(row));
        assertFalse(row.isRead());
        assertFalse(row.isCarbon());
        assertEquals(BOB.asBareJid(), row.getCounterpart());
        assertEquals(1, rig.service.find(rig.account, BOB.asBareJid()).countMessages());
    }

    @Test
    public void callMissedElsewhereSuccessIsAcceptedCarbon() throws Exception {
        rig.emit(
                "callMissed",
                "{\"sid\":\"s1\",\"from\":\"bob@example.org/phone\",\"media\":[\"audio\"],"
                        + "\"delay\":1700000000000,\"reason\":\"success\",\"elsewhere\":true}");
        final Message row = row();
        assertTrue(successful(row));
        assertTrue(row.isCarbon());
    }

    @Test
    public void localCandidateGoesOutWithAddCallCandidate() throws Exception {
        final var rtp = ringing();
        final int from = rig.glue().calls.size();
        rtp.onIceCandidate(new IceCandidate("0", 0, "candidate:1 1 udp 2122260223 10.0.0.2 4000 typ host"));
        rig.drain();
        rig.drain();
        assertEquals(
                List.of(
                        "addCallCandidate s1 {\"candidate\":\"candidate:1 1 udp 2122260223 10.0.0.2"
                                + " 4000 typ host\",\"mid\":\"0\",\"mLineIndex\":0,\"ufrag\":\"\"}"),
                rig.callsAfter(from));
    }

    private JingleManager.RtpSessionProposal proposed() throws InterruptedException {
        final JingleManager.RtpSessionProposal[] out = new JingleManager.RtpSessionProposal[1];
        onExecutor(() -> out[0] = manager().proposeJingleRtpSession(BOB, Set.of(Media.AUDIO)));
        assertNotNull(out[0]);
        return out[0];
    }

    private RtpEndUserState endState(final JingleManager.RtpSessionProposal proposal) {
        final var terminated = manager().getTerminalSessionState(proposal.with, proposal.sessionId);
        return terminated == null ? null : terminated.state();
    }

    private Message outgoingRow(final String sid) {
        final Conversation conversation = rig.service.find(rig.account, BOB.asBareJid());
        return conversation == null ? null : conversation.findRtpSession(sid, Message.STATUS_SEND);
    }

    @Test
    public void proposeSendsCallWithOurSid() throws Exception {
        final int from = rig.glue().calls.size();
        final var proposal = proposed();
        assertEquals(
                List.of("call bob@example.org [\"audio\"] " + proposal.sessionId),
                rig.callsAfter(from));
    }

    @Test
    public void failedCallEndsTheProposal() throws Exception {
        final int from = rig.glue().calls.size();
        final var proposal = proposed();
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"Call\",\"error\":{\"code\":\"invalidArgument\","
                        + "\"text\":\"sid\"},\"value\":\"\"}");
        assertEquals(RtpEndUserState.CONNECTIVITY_ERROR, endState(proposal));
        assertFalse(manager().matchingProposal(BOB).isPresent());
    }

    @Test
    public void callRingingMovesTheProposalToRinging() throws Exception {
        final var proposal = proposed();
        assertNotEquals(Connection.STATE_DIALING, proposal.getCallIntegration().getState());
        rig.emit(
                "callRinging",
                "{\"sid\":\"" + proposal.sessionId + "\",\"from\":\"bob@example.org/phone\"}");
        assertEquals(Connection.STATE_DIALING, proposal.getCallIntegration().getState());
        assertTrue(manager().matchingProposal(BOB).isPresent());
    }

    private JingleRtpConnection accepted(final JingleManager.RtpSessionProposal proposal)
            throws InterruptedException {
        rig.emit(
                "callAccepted",
                "{\"sid\":\"" + proposal.sessionId + "\",\"from\":\"bob@example.org/phone\"}");
        final var rtp = manager().findRtpConnection(proposal.sessionId);
        assertNotNull(rtp);
        return rtp;
    }

    @Test
    public void callAcceptedMakesTheConnectionAndAsksIceServers() throws Exception {
        final var proposal = proposed();
        final int from = rig.glue().calls.size();
        final var rtp = accepted(proposal);
        assertEquals(BOB, rtp.getWith());
        assertEquals(State.PROCEED, rtp.getState());
        assertFalse(manager().matchingProposal(BOB).isPresent());
        assertEquals(List.of("iceServers"), rig.callsAfter(from));
        rig.emit(
                "callAccepted",
                "{\"sid\":\"" + proposal.sessionId + "\",\"from\":\"bob@example.org/phone\"}");
        assertTrue(rtp == manager().findRtpConnection(proposal.sessionId));
        assertEquals(List.of("iceServers"), rig.callsAfter(from));
    }

    @Test
    public void callAcceptedThenNoWebRtcEndsTheCall() throws Exception {
        final var proposal = proposed();
        final int from = rig.glue().calls.size();
        final var rtp = accepted(proposal);
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"IceServers\",\"value\":{\"relayOnly\":false,\"servers\":[]}}");
        assertEquals(State.TERMINATED_APPLICATION_FAILURE, rtp.getState());
        assertEquals(
                List.of(
                        "iceServers",
                        "endCall " + proposal.sessionId + " failed-application",
                        "closeIceServers req-" + from),
                rig.callsAfter(from));
        assertNull(manager().findRtpConnection(proposal.sessionId));
    }

    @Test
    public void failedIceServersStillClosesTheSet() throws Exception {
        final var proposal = proposed();
        final int from = rig.glue().calls.size();
        accepted(proposal);
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"IceServers\",\"error\":{\"code\":\"timeout\",\"text\":\"t\"}}");
        assertEquals(
                List.of(
                        "iceServers",
                        "endCall " + proposal.sessionId + " failed-application",
                        "closeIceServers req-" + from),
                rig.callsAfter(from));
    }

    @Test
    public void callEndedBeforeIceServersClosesTheSetWhenTheResultComes() throws Exception {
        final var proposal = proposed();
        final int from = rig.glue().calls.size();
        final var rtp = accepted(proposal);
        onExecutor(rtp::endCall);
        assertEquals(State.RETRACTED_RACED, rtp.getState());
        assertEquals(
                List.of("iceServers", "endCall " + proposal.sessionId + " cancel"),
                rig.callsAfter(from));
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"IceServers\",\"value\":{\"relayOnly\":false,\"servers\":[]}}");
        assertEquals(
                List.of(
                        "iceServers",
                        "endCall " + proposal.sessionId + " cancel",
                        "closeIceServers req-" + from),
                rig.callsAfter(from));
    }

    @Test
    public void hangUpAfterCallAcceptedSendsEndCallCancel() throws Exception {
        final var proposal = proposed();
        final var rtp = accepted(proposal);
        final int from = rig.glue().calls.size();
        onExecutor(rtp::endCall);
        assertEquals(State.RETRACTED_RACED, rtp.getState());
        assertEquals(List.of("endCall " + proposal.sessionId + " cancel"), rig.callsAfter(from));
    }

    @Test
    public void endedVideoCallKeepsVideoForRetry() throws Exception {
        final JingleManager.RtpSessionProposal[] proposal = new JingleManager.RtpSessionProposal[1];
        onExecutor(
                () ->
                        proposal[0] =
                                manager()
                                        .proposeJingleRtpSession(
                                                BOB, Set.of(Media.AUDIO, Media.VIDEO)));
        final var rtp = accepted(proposal[0]);
        onExecutor(rtp::endCall);
        assertEquals(Set.of(Media.AUDIO, Media.VIDEO), rtp.getMedia());
        assertEquals(
                Set.of(Media.AUDIO, Media.VIDEO),
                manager().getTerminalSessionState(BOB, proposal[0].sessionId).media());
    }

    @Test
    public void callAnswerSetsTheRemoteDescription() throws Exception {
        final var proposal = proposed();
        final var rtp = accepted(proposal);
        onExecutor(() -> rtp.transitionOrThrow(State.SESSION_INITIALIZED_PRE_APPROVED));
        final int from = rig.glue().calls.size();
        rig.emit(
                "callAnswer",
                "{\"sid\":\"" + proposal.sessionId + "\",\"sdp\":\"v=0\\r\\na=bisat-answer\"}");
        final List<String> logged = new ArrayList<>();
        for (final var item : ShadowLog.getLogsForTag("WebRTCWrapper")) {
            logged.add(item.msg);
        }
        final int set = logged.indexOf("setting remote description ANSWER:");
        assertTrue(set >= 0);
        assertEquals(List.of("v=0", "a=bisat-answer"), logged.subList(set + 1, set + 3));
        assertEquals(State.TERMINATED_APPLICATION_FAILURE, rtp.getState());
        assertEquals(
                List.of("endCall " + proposal.sessionId + " failed-application"),
                rig.callsAfter(from));
    }

    @Test
    public void callAnswerOfUnknownSidIsDropped() throws Exception {
        final var proposal = proposed();
        final var rtp = accepted(proposal);
        onExecutor(() -> rtp.transitionOrThrow(State.SESSION_INITIALIZED_PRE_APPROVED));
        final int from = rig.glue().calls.size();
        rig.emit("callAnswer", "{\"sid\":\"s9\",\"sdp\":\"v=0\"}");
        assertEquals(State.SESSION_INITIALIZED_PRE_APPROVED, rtp.getState());
        assertEquals(List.of(), rig.callsAfter(from));
    }

    private JingleRtpConnection running() throws Exception {
        final var rtp = offered();
        onExecutor(() -> rtp.transitionOrThrow(State.SESSION_ACCEPTED));
        return rtp;
    }

    private void renegotiate(final boolean offer, final String kind) throws InterruptedException {
        renegotiate(offer, kind, "[\"audio\"]");
    }

    private void renegotiate(final boolean offer, final String kind, final String media)
            throws InterruptedException {
        rig.emit(
                "callRenegotiate",
                "{\"sid\":\"s1\",\"sdp\":\"v=0\\r\\na=bisat-reneg\",\"offer\":"
                        + offer
                        + ",\"kind\":\""
                        + kind
                        + "\",\"media\":"
                        + media
                        + "}");
    }

    private static List<String> remoteDescription(final String type) {
        final List<String> logged = new ArrayList<>();
        for (final var item : ShadowLog.getLogsForTag("WebRTCWrapper")) {
            logged.add(item.msg);
        }
        final int set = logged.lastIndexOf("setting remote description " + type + ":");
        return set < 0 ? null : logged.subList(set + 1, set + 3);
    }

    @Test
    public void callRenegotiateIceRestartOfferSetsTheOffer() throws Exception {
        final var rtp = running();
        final int from = rig.glue().calls.size();
        renegotiate(true, "ice-restart");
        assertEquals(List.of("v=0", "a=bisat-reneg"), remoteDescription("OFFER"));
        assertTrue(logged("ignoring PeerConnectionNotInitialized on renegotiation"));
        assertEquals(State.SESSION_ACCEPTED, rtp.getState());
        assertEquals(List.of(), rig.callsAfter(from));
    }

    @Test
    public void callRenegotiateContentAddOfferSetsTheOffer() throws Exception {
        final var rtp = running();
        final int from = rig.glue().calls.size();
        renegotiate(true, "content-add");
        assertEquals(List.of("v=0", "a=bisat-reneg"), remoteDescription("OFFER"));
        assertTrue(logged("ignoring PeerConnectionNotInitialized on renegotiation"));
        assertEquals(State.SESSION_ACCEPTED, rtp.getState());
        assertEquals(List.of(), rig.callsAfter(from));
    }

    private void contentAdd(final String media, final boolean withdrawn)
            throws InterruptedException {
        rig.emit(
                "callContentAdd",
                "{\"sid\":\"s1\",\"media\":[\""
                        + media
                        + "\"],\"mids\":[\"1\"],\"withdrawn\":"
                        + withdrawn
                        + "}");
    }

    @Test
    public void callContentAddOfVideoAsksTheUser() throws Exception {
        final var rtp = running();
        final int from = rig.glue().calls.size();
        contentAdd("video", false);
        final ContentAddition pending = rtp.getPendingContentAddition();
        assertNotNull(pending);
        assertEquals(ContentAddition.Direction.INCOMING, pending.direction);
        assertEquals(Set.of(Media.VIDEO), pending.media());
        assertEquals(RtpEndUserState.INCOMING_CONTENT_ADD, rtp.getEndUserState());
        assertEquals(List.of(), rig.callsAfter(from));
    }

    @Test
    public void callContentAddAcceptCallsAcceptContentAdd() throws Exception {
        final var rtp = running();
        contentAdd("video", false);
        final int from = rig.glue().calls.size();
        onExecutor(() -> rtp.acceptContentAdd(rtp.getPendingContentAddition().summary));
        assertNull(rtp.getPendingContentAddition());
        assertEquals(List.of("acceptContentAdd s1"), rig.callsAfter(from));
    }

    @Test
    public void callContentAddRejectCallsRejectContentAdd() throws Exception {
        final var rtp = running();
        contentAdd("video", false);
        final int from = rig.glue().calls.size();
        onExecutor(rtp::rejectContentAdd);
        assertNull(rtp.getPendingContentAddition());
        assertEquals(List.of("rejectContentAdd s1"), rig.callsAfter(from));
    }

    @Test
    public void callContentAddWithdrawnClearsThePendingAdd() throws Exception {
        final var rtp = running();
        contentAdd("video", false);
        final int from = rig.glue().calls.size();
        contentAdd("video", true);
        assertNull(rtp.getPendingContentAddition());
        assertEquals(List.of(), rig.callsAfter(from));
    }

    @Test
    public void callContentAddOfAudioIsRejected() throws Exception {
        final var rtp = running();
        final int from = rig.glue().calls.size();
        contentAdd("audio", false);
        assertNull(rtp.getPendingContentAddition());
        assertEquals(List.of("rejectContentAdd s1"), rig.callsAfter(from));
    }

    @Test
    public void getMediaFollowsTheRenegotiationMedia() throws Exception {
        final var rtp = running();
        assertEquals(Set.of(Media.AUDIO), rtp.getMedia());
        renegotiate(true, "content-add", "[\"audio\",\"video\"]");
        assertEquals(Set.of(Media.AUDIO, Media.VIDEO), rtp.getMedia());
        renegotiate(true, "content-remove", "[]");
        assertEquals(Set.of(Media.AUDIO, Media.VIDEO), rtp.getMedia());
        onExecutor(rtp::endCall);
        assertTrue(rtp.isTerminated());
        assertEquals(Set.of(Media.AUDIO, Media.VIDEO), rtp.getMedia());
    }

    @Test
    public void callInfoIsLoggedOnly() throws Exception {
        final var rtp = running();
        final int from = rig.glue().calls.size();
        rig.emit("callInfo", "{\"sid\":\"s1\",\"info\":\"hold\"}");
        assertTrue(Rig.log().contains("event=glue_call_info kind=callInfo sid=s1 info=hold"));
        assertNull(rtp.getPendingContentAddition());
        assertEquals(State.SESSION_ACCEPTED, rtp.getState());
        assertEquals(List.of(), rig.callsAfter(from));
    }

    @Test
    public void callRenegotiateAnswerSetsTheAnswer() throws Exception {
        final var rtp = running();
        final int from = rig.glue().calls.size();
        renegotiate(false, "");
        assertEquals(List.of("v=0", "a=bisat-reneg"), remoteDescription("ANSWER"));
        assertEquals(State.TERMINATED_APPLICATION_FAILURE, rtp.getState());
        assertEquals(List.of("endCall s1 failed-application"), rig.callsAfter(from));
    }

    @Test
    public void callRenegotiateBeforeTheSessionIsDropped() throws Exception {
        final var rtp = offered();
        final int from = rig.glue().calls.size();
        renegotiate(true, "ice-restart");
        renegotiate(false, "");
        assertNull(remoteDescription("OFFER"));
        assertNull(remoteDescription("ANSWER"));
        assertEquals(State.SESSION_INITIALIZED_PRE_APPROVED, rtp.getState());
        assertEquals(List.of(), rig.callsAfter(from));
    }

    @Test
    public void connectionFailedAfterConnectedRestartsIceAndKeepsTheCall() throws Exception {
        final var rtp = running();
        final int from = rig.glue().calls.size();
        onExecutor(
                () -> {
                    rtp.onConnectionChange(PeerConnection.PeerConnectionState.CONNECTED);
                    rtp.onConnectionChange(PeerConnection.PeerConnectionState.FAILED);
                });
        final String vanished = "PeerConnection vanished before we could execute restart";
        for (int i = 0; i < 50 && !loggedBy("WebRTCWrapper", vanished); i++) {
            Thread.sleep(100);
        }
        assertTrue(loggedBy("WebRTCWrapper", vanished));
        assertEquals(State.SESSION_ACCEPTED, rtp.getState());
        assertEquals(List.of("discoInfo bob@example.org/phone "), rig.callsAfter(from));
    }

    @Test
    public void firstConnectedAsksThePeerInfoOnce() throws Exception {
        final var rtp = running();
        final int from = rig.glue().calls.size();
        onExecutor(
                () -> {
                    rtp.onConnectionChange(PeerConnection.PeerConnectionState.CONNECTED);
                    rtp.onConnectionChange(PeerConnection.PeerConnectionState.DISCONNECTED);
                    rtp.onConnectionChange(PeerConnection.PeerConnectionState.CONNECTED);
                });
        assertEquals(List.of("discoInfo bob@example.org/phone "), rig.callsAfter(from));
    }

    private static final class Updates implements XmppConnectionService.OnJingleRtpConnectionUpdate {
        final AtomicInteger count = new AtomicInteger();

        @Override
        public void onJingleRtpConnectionUpdate(
                final Account account,
                final Jid with,
                final String sessionId,
                final RtpEndUserState state) {
            count.incrementAndGet();
        }

        @Override
        public void onAudioDeviceChanged(
                final CallIntegration.AudioDevice selectedAudioDevice,
                final Set<CallIntegration.AudioDevice> availableAudioDevices) {}
    }

    @Test
    public void peerInfoGivesTheVideoFeatureAndUpdatesTheScreen() throws Exception {
        final var rtp = running();
        final int from = rig.glue().calls.size();
        onExecutor(() -> rtp.onConnectionChange(PeerConnection.PeerConnectionState.CONNECTED));
        rtpUpdateListener = new Updates();
        rig.service.setOnRtpConnectionUpdateListener(rtpUpdateListener);
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"DiscoInfo\",\"value\":{\"identities\":[],\"features\":"
                        + "[\""
                        + Namespace.JINGLE_FEATURE_VIDEO
                        + "\"],\"forms\":[]}}");
        final var info = rig.connection.getManager(DiscoManager.class).get(BOB);
        assertNotNull(info);
        assertTrue(info.hasFeature(Namespace.JINGLE_FEATURE_VIDEO));
        assertEquals(1, rtpUpdateListener.count.get());
        rig.service.removeRtpConnectionUpdateListener(rtpUpdateListener);
    }

    @Test
    public void peerInfoErrorLeavesNoFeatures() throws Exception {
        final var rtp = running();
        final int from = rig.glue().calls.size();
        onExecutor(() -> rtp.onConnectionChange(PeerConnection.PeerConnectionState.CONNECTED));
        rig.emit(
                "result",
                "{\"id\":\"req-"
                        + from
                        + "\",\"op\":\"DiscoInfo\",\"error\":{\"code\":\"timeout\",\"text\":\"x\"}}");
        assertNull(rig.connection.getManager(DiscoManager.class).get(BOB));
        assertTrue(
                Rig.log().contains("event=call_peer_info_failed with=bob@example.org/phone code=timeout"));
    }

    @Test
    public void retractSendsEndCallCancel() throws Exception {
        final var proposal = proposed();
        final int from = rig.glue().calls.size();
        onExecutor(() -> manager().retractSessionProposal(BOB));
        assertEquals(List.of("endCall " + proposal.sessionId + " cancel"), rig.callsAfter(from));
        assertFalse(manager().matchingProposal(BOB).isPresent());
        assertFalse(successful(outgoingRow(proposal.sessionId)));
    }

    @Test
    public void callEndedDeclineEndsTheProposal() throws Exception {
        proposalEndsDeclined("decline");
    }

    @Test
    public void callEndedBusyEndsTheProposal() throws Exception {
        proposalEndsDeclined("busy");
    }

    @Test
    public void callEndedGoneEndsTheProposal() throws Exception {
        proposalEndsDeclined("gone");
    }

    @Test
    public void callEndedConnectivityErrorFailsTheProposal() throws Exception {
        final var proposal = proposed();
        proposalEnded(proposal, "connectivity-error");
        assertEquals(RtpEndUserState.CONNECTIVITY_ERROR, endState(proposal));
        assertFalse(manager().matchingProposal(BOB).isPresent());
        assertNull(outgoingRow(proposal.sessionId));
    }

    @Test
    public void callEndedExpiredEndsTheProposalQuietly() throws Exception {
        final var proposal = proposed();
        proposalEnded(proposal, "expired");
        assertNull(endState(proposal));
        assertFalse(manager().matchingProposal(BOB).isPresent());
        assertNull(outgoingRow(proposal.sessionId));
    }

    @Test
    public void glueStopFailsTheRingingProposal() throws Exception {
        final var proposal = proposed();
        rig.emit(
                "callRinging",
                "{\"sid\":\"" + proposal.sessionId + "\",\"from\":\"bob@example.org/phone\"}");
        assertTrue(JingleManager.isBusy(List.of(rig.account)));
        rig.reconnect();
        assertEquals(RtpEndUserState.CONNECTIVITY_ERROR, endState(proposal));
        assertFalse(manager().matchingProposal(BOB).isPresent());
        assertFalse(JingleManager.isBusy(List.of(rig.account)));
    }

    @Test
    public void glueStopEndsTheRingingIncomingCall() throws Exception {
        final var rtp = ringing();
        final var old = rig.glue();
        final int from = old.calls.size();
        assertTrue(JingleManager.isBusy(List.of(rig.account)));
        rig.reconnect();
        assertEquals(State.TERMINATED_CONNECTIVITY_ERROR, rtp.getState());
        assertNull(manager().findRtpConnection("s1"));
        assertFalse(JingleManager.isBusy(List.of(rig.account)));
        assertEquals(List.of(), rig.callsAfterFor(old, from));
        assertTrue(rig.glue().calls.stream().noneMatch(c -> c.startsWith("endCall")));
    }

    private void proposalEnded(final JingleManager.RtpSessionProposal proposal, final String reason)
            throws InterruptedException {
        rig.emit(
                "callEnded",
                "{\"sid\":\""
                        + proposal.sessionId
                        + "\",\"reason\":\""
                        + reason
                        + "\",\"elsewhere\":false}");
    }

    private void proposalEndsDeclined(final String reason) throws Exception {
        final var proposal = proposed();
        proposalEnded(proposal, reason);
        assertEquals(RtpEndUserState.DECLINED_OR_BUSY, endState(proposal));
        assertFalse(manager().matchingProposal(BOB).isPresent());
        assertFalse(successful(outgoingRow(proposal.sessionId)));
    }

    @Test
    public void iceSetMapsTheUrlsAsGiven() {
        final var set =
                CallHandler.iceSet(
                        "{\"relayOnly\":false,\"servers\":["
                                + "{\"url\":\"stun:turn.example.org:3478\"},"
                                + "{\"url\":\"turn:turn.example.org:3478?transport=udp\","
                                + "\"username\":\"u\",\"password\":\"p\"},"
                                + "{\"url\":\"turns:turn.example.org:5349?transport=tcp\"}]}",
                        false);
        assertFalse(set.relayOnly());
        assertEquals(2, set.servers().size());
        final var it = set.servers().iterator();
        final PeerConnection.IceServer stun = it.next();
        final PeerConnection.IceServer turn = it.next();
        assertEquals(List.of("stun:turn.example.org:3478"), stun.urls);
        assertEquals("", stun.username);
        assertEquals(List.of("turn:turn.example.org:3478?transport=udp"), turn.urls);
        assertEquals("u", turn.username);
        assertEquals("p", turn.password);
        assertEquals(
                PeerConnection.TlsCertPolicy.TLS_CERT_POLICY_INSECURE_NO_CHECK,
                turn.tlsCertPolicy);
    }

    @Test
    public void noServersFailsClosedUnderAProxy() {
        assertTrue(CallHandler.IceSet.none(true).relayOnly());
        assertFalse(CallHandler.IceSet.none(false).relayOnly());
        assertTrue(CallHandler.iceSet("not json", true).relayOnly());
        assertFalse(CallHandler.iceSet("not json", false).relayOnly());
        assertTrue(CallHandler.iceSet("not json", true).servers().isEmpty());
    }

    @Test
    public void relayOnlySetsRelay() {
        final var proxied =
                CallHandler.iceSet(
                        "{\"relayOnly\":true,\"servers\":[{\"url\":"
                                + "\"turn:127.0.0.1:40000?transport=tcp\","
                                + "\"username\":\"u\",\"password\":\"p\"}]}",
                        true);
        assertTrue(proxied.relayOnly());
        assertEquals(
                PeerConnection.IceTransportsType.RELAY,
                WebRTCWrapper.buildConfiguration(proxied.servers(), true, proxied.useRelay(false))
                        .iceTransportsType);
        final var direct = CallHandler.iceSet("{\"relayOnly\":false,\"servers\":[]}", false);
        assertEquals(
                PeerConnection.IceTransportsType.ALL,
                WebRTCWrapper.buildConfiguration(direct.servers(), true, direct.useRelay(false))
                        .iceTransportsType);
        assertEquals(
                PeerConnection.IceTransportsType.RELAY,
                WebRTCWrapper.buildConfiguration(direct.servers(), true, direct.useRelay(true))
                        .iceTransportsType);
    }
}
