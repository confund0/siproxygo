package com.siproxygo.xmpp.jingle;

import android.content.Intent;
import android.telecom.TelecomManager;
import android.telecom.VideoProfile;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.common.base.Joiner;
import com.google.common.base.Optional;
import com.google.common.base.Preconditions;
import com.google.common.base.Stopwatch;
import com.google.common.base.Strings;
import com.google.common.base.Throwables;
import com.google.common.collect.ImmutableSet;
import com.google.common.util.concurrent.ListenableFuture;
import com.siproxygo.AppSettings;
import com.siproxygo.Config;
import com.siproxygo.bisat.BisatLog;
import com.siproxygo.bisat.CallHandler;
import com.siproxygo.bisat.GoGlue;
import com.siproxygo.bisat.ResultHandler;
import com.siproxygo.bisat.RoomHandler;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Conversational;
import com.siproxygo.entities.Message;
import com.siproxygo.entities.RtpSessionStatus;
import com.siproxygo.services.CallIntegration;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.ui.RtpSessionActivity;
import com.siproxygo.xml.Namespace;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.manager.DiscoManager;
import com.siproxygo.xmpp.manager.JingleManager;
import com.siproxygo.android.xmpp.model.disco.info.InfoQuery;
import com.siproxygo.android.xmpp.model.jingle.Reason;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import org.json.JSONException;
import org.json.JSONObject;
import org.webrtc.EglBase;
import org.webrtc.IceCandidate;
import org.webrtc.PeerConnection;
import org.webrtc.VideoTrack;

public class JingleRtpConnection extends AbstractJingleConnection
        implements WebRTCWrapper.EventCallback, CallIntegration.Callback, OngoingRtpSession {

    public static final List<State> STATES_SHOWING_ONGOING_CALL =
            Arrays.asList(
                    State.PROPOSED,
                    State.PROCEED,
                    State.SESSION_INITIALIZED_PRE_APPROVED,
                    State.SESSION_ACCEPTED);
    private static final long BUSY_TIME_OUT = 30;

    private final WebRTCWrapper webRTCWrapper = new WebRTCWrapper(this);
    private final CallIntegration callIntegration;
    private final Message message;

    private Set<Media> proposedMedia;
    private Set<Media> sessionMedia;
    private ContentAddition incomingContentAdd;
    private Set<Media> acceptedContentAdd;
    private final Stopwatch sessionDuration = Stopwatch.createUnstarted();
    private final Queue<PeerConnection.PeerConnectionState> stateHistory = new LinkedList<>();
    private ScheduledFuture<?> ringingTimeoutFuture;
    private boolean peerInfoRequested;
    private String heldOffer;
    private String iceSetId;
    private boolean iceSetResult;
    private boolean iceSetClosed;

    public JingleRtpConnection(
            final XmppConnectionService service, final Id id, final Jid initiator) {
        this(service, id, initiator, new CallIntegration(service.getApplicationContext()));
        this.callIntegration.setAddress(
                CallIntegration.address(id.with.asBareJid()), TelecomManager.PRESENTATION_ALLOWED);
        final var contact = id.getContact();
        this.callIntegration.setCallerDisplayName(
                contact.getDisplayName(), TelecomManager.PRESENTATION_ALLOWED);
        this.callIntegration.setInitialized();
    }

    public JingleRtpConnection(
            final XmppConnectionService service,
            final Id id,
            final Jid initiator,
            final CallIntegration callIntegration) {
        super(service, id, initiator);
        final Conversation conversation =
                service.findOrCreateConversation(id.account, id.with.asBareJid(), false, false);
        this.message =
                new Message(
                        conversation,
                        isInitiator() ? Message.STATUS_SEND : Message.STATUS_RECEIVED,
                        Message.TYPE_RTP_SESSION,
                        id.sessionId);
        this.callIntegration = callIntegration;
        this.callIntegration.setCallback(this);
    }

    @Override
    public synchronized void notifyRebound() {
        if (isTerminated()) {
            return;
        }
        webRTCWrapper.close();
        if (isResponder() && isInState(State.PROPOSED, State.SESSION_INITIALIZED)) {
            xmppConnectionService.getNotificationService().cancelIncomingCallNotification();
        }
        if (isInState(
                State.SESSION_INITIALIZED,
                State.SESSION_INITIALIZED_PRE_APPROVED,
                State.SESSION_ACCEPTED)) {
            sendSessionTerminate(new Reason.ConnectivityError());
        } else {
            transitionOrThrow(State.TERMINATED_CONNECTIVITY_ERROR);
            finish();
        }
    }

    public synchronized void receiveContentAdd(
            final Map<String, Media> contents, final boolean withdrawn) {
        if (withdrawn) {
            this.acceptedContentAdd = null;
            final ContentAddition pending = this.incomingContentAdd;
            if (pending != null) {
                this.incomingContentAdd = pending.without(contents.keySet());
                updateEndUserState();
            }
            return;
        }
        final ContentAddition addition = ContentAddition.incoming(contents);
        if (isInState(State.SESSION_ACCEPTED)
                && Media.audioOnly(getMedia())
                && Media.videoOnly(addition.media())) {
            Log.d(Config.LOGTAG, id.account.getJid().asBareJid() + ": received " + addition);
            this.incomingContentAdd = addition;
            updateEndUserState();
        } else {
            glue("RejectContentAdd", g -> g.rejectContentAdd(id.sessionId), null);
        }
    }

    public synchronized void acceptContentAdd(
            @NonNull final Set<ContentAddition.Summary> contentAddition) {
        final ContentAddition incomingContentAdd = this.incomingContentAdd;
        if (incomingContentAdd == null) {
            throw new IllegalStateException("No incoming content add");
        }
        if (!contentAddition.equals(incomingContentAdd.summary)) {
            throw new IllegalStateException(
                    "Accepted content add does not match pending content-add");
        }
        this.incomingContentAdd = null;
        this.acceptedContentAdd = incomingContentAdd.media();
        updateEndUserState();
        glue(
                "AcceptContentAdd",
                g -> g.acceptContentAdd(id.sessionId),
                this::acceptContentAddResult);
    }

    private synchronized void acceptContentAddResult(final ResultHandler.Result result) {
        if (!result.ok()) {
            this.acceptedContentAdd = null;
        }
    }

    public synchronized void rejectContentAdd() {
        if (this.incomingContentAdd == null) {
            throw new IllegalStateException("No incoming content add");
        }
        this.incomingContentAdd = null;
        updateEndUserState();
        glue("RejectContentAdd", g -> g.rejectContentAdd(id.sessionId), null);
    }

    private void failureToAcceptSession(final Throwable throwable) {
        if (isTerminated()) {
            return;
        }
        final Throwable rootCause = Throwables.getRootCause(throwable);
        Log.d(Config.LOGTAG, "unable to send session accept", rootCause);
        webRTCWrapper.close();
        sendSessionTerminate(Reason.ofThrowable(rootCause), rootCause.getMessage());
    }

    public void deliverFailedProceed(final String message) {
        Log.d(
                Config.LOGTAG,
                id.account.getJid().asBareJid()
                        + ": receive message error for proceed message ("
                        + Strings.nullToEmpty(message)
                        + ")");
        if (transition(State.TERMINATED_CONNECTIVITY_ERROR)) {
            webRTCWrapper.close();
            Log.d(
                    Config.LOGTAG,
                    id.account.getJid().asBareJid() + ": transitioned into connectivity error");
            this.finish();
        }
    }

    private void acceptedOnOtherDevice(final String serverMsgId, final long timestamp) {
        if (serverMsgId != null) {
            this.message.setServerMsgId(serverMsgId);
        }
        this.message.setTime(timestamp);
        this.message.setCarbon(true);
        this.writeLogMessageSuccess(0);
        this.xmppConnectionService.getNotificationService().cancelIncomingCallNotification();
        this.finish();
    }

    private void receiveRejectFromMyself(String serverMsgId, long timestamp) {
        if (transition(State.REJECTED)) {
            this.xmppConnectionService.getNotificationService().cancelIncomingCallNotification();
            this.finish();
            if (serverMsgId != null) {
                this.message.setServerMsgId(serverMsgId);
            }
            this.message.setTime(timestamp);
            this.message.setCarbon(true);
            writeLogMessageMissed();
        } else {
            Log.d(
                    Config.LOGTAG,
                    "not able to transition into REJECTED because already in " + this.state);
        }
    }

    public synchronized void receivePropose(final long timestamp) {
        if (transition(State.PROPOSED)) {
            this.message.setTime(timestamp);
            startRinging();
            if (Config.JINGLE_MESSAGE_INIT_STRICT_DEVICE_TIMEOUT
                    || id.getContact().showInContactList()) {
                glue("RingingCall", g -> g.ringingCall(id.sessionId), null);
            }
        } else {
            Log.d(
                    Config.LOGTAG,
                    id.account.getJid() + ": ignoring call proposal because already in " + state);
        }
    }

    public synchronized void acceptReplacing(final long timestamp) {
        if (!transition(State.PROPOSED)) {
            Log.d(
                    Config.LOGTAG,
                    id.account.getJid() + ": ignoring call proposal because already in " + state);
            return;
        }
        this.message.setTime(timestamp);
        acceptCall();
        startCallScreen(Intent.ACTION_VIEW);
    }

    public synchronized void receiveOffer(final String sdp) {
        if (isInState(State.PROPOSED)) {
            this.heldOffer = sdp;
            return;
        }
        if (!transition(State.SESSION_INITIALIZED_PRE_APPROVED)) {
            Log.d(
                    Config.LOGTAG,
                    id.account.getJid().asBareJid() + ": ignoring offer while in state " + state);
            return;
        }
        final Set<Media> media = getMedia();
        discoverIceServers(iceServers -> answerOffer(media, sdp, iceServers));
    }

    private synchronized void answerOffer(
            final Set<Media> media,
            final String sdp,
            final CallHandler.IceSet iceServers) {
        if (isTerminated()) {
            Log.w(
                    Config.LOGTAG,
                    id.account.getJid().asBareJid()
                            + ": ICE servers got discovered when session was already terminated."
                            + " nothing to do.");
            return;
        }
        try {
            setupWebRTC(media, iceServers, true);
        } catch (final WebRTCWrapper.InitializationException e) {
            Log.d(Config.LOGTAG, id.account.getJid().asBareJid() + ": unable to initialize WebRTC");
            webRTCWrapper.close();
            sendSessionTerminate(new Reason.FailedApplication(), e.getMessage());
            return;
        }
        try {
            this.webRTCWrapper
                    .setRemoteDescription(
                            new org.webrtc.SessionDescription(
                                    org.webrtc.SessionDescription.Type.OFFER, sdp))
                    .get();
            final org.webrtc.SessionDescription answer =
                    this.webRTCWrapper.setLocalDescription(false).get();
            transitionOrThrow(State.SESSION_ACCEPTED);
            glue(
                    "AnswerCall",
                    g -> g.answerCall(id.sessionId, answer.description),
                    this::glueFailed);
            webRTCWrapper.setIsReadyToReceiveIceCandidates(true);
        } catch (final Exception e) {
            failureToAcceptSession(e);
        }
    }

    public synchronized void receiveAnswer(final String sdp) {
        if (isResponder() || !transition(State.SESSION_ACCEPTED)) {
            Log.d(
                    Config.LOGTAG,
                    String.format(
                            "%s: received session-accept while in state %s",
                            id.account.getJid().asBareJid(), state));
            return;
        }
        try {
            this.webRTCWrapper
                    .setRemoteDescription(
                            new org.webrtc.SessionDescription(
                                    org.webrtc.SessionDescription.Type.ANSWER, sdp))
                    .get();
        } catch (final Exception e) {
            Log.d(
                    Config.LOGTAG,
                    id.account.getJid().asBareJid()
                            + ": unable to set remote description after receiving session-accept",
                    Throwables.getRootCause(e));
            webRTCWrapper.close();
            sendSessionTerminate(
                    new Reason.FailedApplication(), Throwables.getRootCause(e).getMessage());
        }
    }

    public synchronized void receiveRenegotiation(
            final String sdp, final boolean offer, final String kind, final Set<Media> media) {
        if (!isInState(State.SESSION_ACCEPTED)) {
            Log.d(
                    Config.LOGTAG,
                    id.account.getJid().asBareJid() + ": ignoring renegotiation in state " + state);
            return;
        }
        setSessionMedia(media);
        if (!offer) {
            receiveRenegotiationAnswer(sdp);
            return;
        }
        final boolean contentAdd = "content-add".equals(kind);
        try {
            webRTCWrapper
                    .setRemoteDescription(
                            new org.webrtc.SessionDescription(
                                    org.webrtc.SessionDescription.Type.OFFER, sdp))
                    .get();
            final Set<Media> accepted = this.acceptedContentAdd;
            if (contentAdd && accepted != null) {
                this.acceptedContentAdd = null;
                for (final Media added : accepted) {
                    webRTCWrapper.addTrack(added);
                }
            }
            final org.webrtc.SessionDescription answer =
                    webRTCWrapper.setLocalDescription(false).get();
            glue(
                    "AnswerRenegotiation",
                    g -> g.answerRenegotiation(id.sessionId, answer.description),
                    this::glueFailed);
            webRTCWrapper.setIsReadyToReceiveIceCandidates(true);
        } catch (final Exception e) {
            final Throwable rootCause = Throwables.getRootCause(e);
            if (rootCause instanceof WebRTCWrapper.PeerConnectionNotInitialized) {
                Log.d(Config.LOGTAG, "ignoring PeerConnectionNotInitialized on renegotiation");
                return;
            }
            Log.d(Config.LOGTAG, "failure to apply renegotiation " + kind, rootCause);
            webRTCWrapper.close();
            sendSessionTerminate(Reason.ofThrowable(rootCause), rootCause.getMessage());
        }
    }

    private void receiveRenegotiationAnswer(final String sdp) {
        try {
            this.webRTCWrapper
                    .setRemoteDescription(
                            new org.webrtc.SessionDescription(
                                    org.webrtc.SessionDescription.Type.ANSWER, sdp))
                    .get();
        } catch (final Exception e) {
            final Throwable rootCause = Throwables.getRootCause(e);
            Log.d(
                    Config.LOGTAG,
                    id.account.getJid().asBareJid()
                            + ": unable to set remote description of the renegotiation answer",
                    rootCause);
            webRTCWrapper.close();
            sendSessionTerminate(new Reason.FailedApplication(), rootCause.getMessage());
        }
    }

    public synchronized void receiveCandidate(
            final String mid, final int mLineIndex, final String candidate) {
        if (candidate.isEmpty() || !isInState(State.SESSION_ACCEPTED)) {
            Log.d(
                    Config.LOGTAG,
                    id.account.getJid().asBareJid() + ": ignoring candidate in state " + state);
            return;
        }
        final IceCandidate iceCandidate = new IceCandidate(mid, mLineIndex, candidate);
        Log.d(Config.LOGTAG, "received candidate: " + iceCandidate);
        try {
            this.webRTCWrapper.addIceCandidate(iceCandidate);
        } catch (final IllegalStateException e) {
            Log.d(Config.LOGTAG, id.account.getJid().asBareJid() + ": unable to add candidate", e);
        }
    }

    public synchronized void receiveEnded(
            final String reason, final String text, final String by, final boolean elsewhere) {
        final State previous = this.state;
        Log.d(
                Config.LOGTAG,
                id.account.getJid().asBareJid()
                        + ": call ended reason="
                        + reason
                        + "("
                        + text
                        + ") by="
                        + by
                        + " elsewhere="
                        + elsewhere
                        + " while in state "
                        + previous);
        if (isTerminated()) {
            return;
        }
        final long now = System.currentTimeMillis();
        if (elsewhere) {
            if ("success".equals(reason)) {
                if (transition(State.ACCEPTED)) {
                    acceptedOnOtherDevice(null, now);
                }
            } else {
                receiveRejectFromMyself(null, now);
            }
            return;
        }
        final boolean beforeSession = previous == State.PROPOSED || previous == State.PROCEED;
        final State failure = reason.isEmpty() ? null : reasonToState(reason);
        if (beforeSession
                && !"peer".equals(by)
                && (failure == State.TERMINATED_CONNECTIVITY_ERROR
                        || failure == State.TERMINATED_SECURITY_ERROR
                        || failure == State.TERMINATED_APPLICATION_FAILURE)) {
            webRTCWrapper.close();
            transitionOrThrow(failure);
            xmppConnectionService.getNotificationService().cancelIncomingCallNotification();
            if (failure != State.TERMINATED_CONNECTIVITY_ERROR) {
                writeLogMessage(failure);
            }
            finish();
            return;
        }
        if (beforeSession) {
            final State target =
                    previous == State.PROCEED ? State.RETRACTED_RACED : State.RETRACTED;
            transitionOrThrow(target);
            xmppConnectionService.getNotificationService().cancelIncomingCallNotification();
            xmppConnectionService.getNotificationService().pushMissedCallNow(message);
            this.message.setTime(now);
            if (target == State.RETRACTED) {
                this.message.markUnread();
            }
            writeLogMessageMissed();
            finish();
            return;
        }
        webRTCWrapper.close();
        final State target =
                reason.isEmpty() ? State.TERMINATED_APPLICATION_FAILURE : reasonToState(reason);
        transitionOrThrow(target);
        if (previous == State.SESSION_INITIALIZED && isResponder()) {
            message.markUnread();
            xmppConnectionService.getNotificationService().cancelIncomingCallNotification();
            xmppConnectionService.getNotificationService().pushMissedCallNow(message);
        }
        writeLogMessage(target);
        finish();
    }

    private static State reasonToState(final String reason) {
        return switch (reason) {
            case "success" -> State.TERMINATED_SUCCESS;
            case "decline", "busy" -> State.TERMINATED_DECLINED_OR_BUSY;
            case "cancel", "timeout" -> State.TERMINATED_CANCEL_OR_TIMEOUT;
            case "security-error" -> State.TERMINATED_SECURITY_ERROR;
            case "failed-application", "unsupported-transports", "unsupported-applications" ->
                    State.TERMINATED_APPLICATION_FAILURE;
            default -> State.TERMINATED_CONNECTIVITY_ERROR;
        };
    }

    private void glue(
            final String op,
            final Function<GoGlue, String> call,
            @Nullable final Consumer<ResultHandler.Result> onResult) {
        id.account.getXmppConnection().call(op, call, onResult);
    }

    private synchronized void glueFailed(final ResultHandler.Result result) {
        if (result.ok() || isTerminated()) {
            return;
        }
        terminateTransport();
        sendSessionTerminate(
                new Reason.FailedApplication(), result.op() + ": " + result.error().shortText());
    }

    private void startRinging() {
        this.callIntegration.setRinging();
        Log.d(
                Config.LOGTAG,
                id.account.getJid().asBareJid()
                        + ": received call from "
                        + id.with
                        + ". start ringing");
        ringingTimeoutFuture =
                JingleManager.schedule(this::ringingTimeout, BUSY_TIME_OUT, TimeUnit.SECONDS);
        if (CallIntegration.selfManaged(xmppConnectionService)) {
            return;
        }
        xmppConnectionService.getNotificationService().startRinging(id, getMedia());
    }

    private synchronized void ringingTimeout() {
        Log.d(Config.LOGTAG, id.account.getJid().asBareJid() + ": timeout reached for ringing");
        switch (this.state) {
            case PROPOSED -> {
                message.markUnread();
                rejectCallFromProposed();
            }
        }
        xmppConnectionService.getNotificationService().pushMissedCallNow(message);
    }

    private void cancelRingingTimeout() {
        final ScheduledFuture<?> future = this.ringingTimeoutFuture;
        if (future != null && !future.isCancelled()) {
            future.cancel(false);
        }
    }

    public synchronized void receiveAccepted() {
        final Set<Media> media =
                Preconditions.checkNotNull(
                        this.proposedMedia, "Proposed media has to be set before handling proceed");
        Preconditions.checkState(media.size() > 0, "Proposed media should not be empty");
        if (!transition(State.PROCEED)) {
            Log.d(
                    Config.LOGTAG,
                    String.format(
                            "%s: ignoring proceed because already in %s",
                            id.account.getJid().asBareJid(), this.state));
            return;
        }
        this.message.setTime(System.currentTimeMillis());
        this.sendSessionInitiate(media, State.SESSION_INITIALIZED_PRE_APPROVED);
    }

    private void sendSessionInitiate(final Set<Media> media, final State targetState) {
        Log.d(Config.LOGTAG, id.account.getJid().asBareJid() + ": prepare session-initiate");
        discoverIceServers(iceServers -> sendSessionInitiate(media, targetState, iceServers));
    }

    private synchronized void sendSessionInitiate(
            final Set<Media> media,
            final State targetState,
            final CallHandler.IceSet iceServers) {
        if (isTerminated()) {
            Log.w(
                    Config.LOGTAG,
                    id.account.getJid().asBareJid()
                            + ": ICE servers got discovered when session was already terminated."
                            + " nothing to do.");
            return;
        }
        try {
            setupWebRTC(media, iceServers, true);
        } catch (final WebRTCWrapper.InitializationException e) {
            Log.d(Config.LOGTAG, id.account.getJid().asBareJid() + ": unable to initialize WebRTC");
            webRTCWrapper.close();
            sendRetract(Reason.ofThrowable(e));
            return;
        }
        try {
            final org.webrtc.SessionDescription offer =
                    this.webRTCWrapper.setLocalDescription(false).get();
            transitionOrThrow(targetState);
            glue("OfferCall", g -> g.offerCall(id.sessionId, offer.description), this::glueFailed);
            webRTCWrapper.setIsReadyToReceiveIceCandidates(true);
        } catch (final Exception e) {
            failureToInitiateSession(e, targetState);
        }
    }

    private void failureToInitiateSession(final Throwable throwable, final State targetState) {
        if (isTerminated()) {
            return;
        }
        Log.d(
                Config.LOGTAG,
                id.account.getJid().asBareJid() + ": unable to sendSessionInitiate",
                Throwables.getRootCause(throwable));
        webRTCWrapper.close();
        final Reason reason = Reason.ofThrowable(throwable);
        if (isInState(targetState)) {
            sendSessionTerminate(reason, throwable.getMessage());
        } else {
            sendRetract(reason);
        }
    }

    private void sendRetract(final Reason reason) {
        final String condition = reason.getName();
        glue("EndCall", g -> g.endCall(id.sessionId, condition), null);
        transitionOrThrow(reasonToState(reason));
        this.finish();
    }

    protected void sendSessionTerminate(final Reason reason) {
        sendSessionTerminate(reason, null);
    }

    protected void sendSessionTerminate(final Reason reason, final String text) {
        final State previous = this.state;
        final State target = reasonToState(reason);
        transitionOrThrow(target);
        if (previous != State.NULL) {
            writeLogMessage(target);
        }
        Log.d(
                Config.LOGTAG,
                id.account.getJid().asBareJid() + ": ending call " + target + " " + text);
        final String condition = reason.getName();
        glue("EndCall", g -> g.endCall(id.sessionId, condition), null);
        finish();
    }

    public RtpEndUserState getEndUserState() {
        switch (this.state) {
            case NULL, PROPOSED, SESSION_INITIALIZED -> {
                if (isInitiator()) {
                    return RtpEndUserState.RINGING;
                } else {
                    return RtpEndUserState.INCOMING_CALL;
                }
            }
            case PROCEED -> {
                if (isInitiator()) {
                    return RtpEndUserState.RINGING;
                } else {
                    return RtpEndUserState.ACCEPTING_CALL;
                }
            }
            case SESSION_INITIALIZED_PRE_APPROVED -> {
                if (isInitiator()) {
                    return RtpEndUserState.RINGING;
                } else {
                    return RtpEndUserState.CONNECTING;
                }
            }
            case SESSION_ACCEPTED -> {
                final ContentAddition ca = getPendingContentAddition();
                if (ca != null && ca.direction == ContentAddition.Direction.INCOMING) {
                    return RtpEndUserState.INCOMING_CONTENT_ADD;
                }
                return getPeerConnectionStateAsEndUserState();
            }
            case REJECTED, REJECTED_RACED, TERMINATED_DECLINED_OR_BUSY -> {
                if (isInitiator()) {
                    return RtpEndUserState.DECLINED_OR_BUSY;
                } else {
                    return RtpEndUserState.ENDED;
                }
            }
            case TERMINATED_SUCCESS, ACCEPTED, RETRACTED, TERMINATED_CANCEL_OR_TIMEOUT -> {
                return RtpEndUserState.ENDED;
            }
            case RETRACTED_RACED -> {
                if (isInitiator()) {
                    return RtpEndUserState.ENDED;
                } else {
                    return RtpEndUserState.RETRACTED;
                }
            }
            case TERMINATED_CONNECTIVITY_ERROR -> {
                return zeroDuration()
                        ? RtpEndUserState.CONNECTIVITY_ERROR
                        : RtpEndUserState.CONNECTIVITY_LOST_ERROR;
            }
            case TERMINATED_APPLICATION_FAILURE -> {
                return RtpEndUserState.APPLICATION_ERROR;
            }
            case TERMINATED_SECURITY_ERROR -> {
                return RtpEndUserState.SECURITY_ERROR;
            }
        }
        throw new IllegalStateException(
                String.format("%s has no equivalent EndUserState", this.state));
    }

    private RtpEndUserState getPeerConnectionStateAsEndUserState() {
        final PeerConnection.PeerConnectionState state;
        try {
            state = webRTCWrapper.getState();
        } catch (final WebRTCWrapper.PeerConnectionNotInitialized e) {
            return RtpEndUserState.ENDING_CALL;
        }
        return switch (state) {
            case CONNECTED -> RtpEndUserState.CONNECTED;
            case NEW, CONNECTING -> RtpEndUserState.CONNECTING;
            case CLOSED -> RtpEndUserState.ENDING_CALL;
            default ->
                    zeroDuration()
                            ? RtpEndUserState.CONNECTIVITY_ERROR
                            : RtpEndUserState.RECONNECTING;
        };
    }

    private boolean isPeerConnectionConnected() {
        try {
            return webRTCWrapper.getState() == PeerConnection.PeerConnectionState.CONNECTED;
        } catch (final WebRTCWrapper.PeerConnectionNotInitialized e) {
            return false;
        }
    }

    private void updateCallIntegrationState() {
        switch (this.state) {
            case NULL, PROPOSED, SESSION_INITIALIZED -> {
                if (isInitiator()) {
                    this.callIntegration.setDialing();
                } else {
                    this.callIntegration.setRinging();
                }
            }
            case PROCEED, SESSION_INITIALIZED_PRE_APPROVED -> {
                if (isInitiator()) {
                    this.callIntegration.setDialing();
                } else {
                    this.callIntegration.setInitialized();
                }
            }
            case SESSION_ACCEPTED -> {
                if (isPeerConnectionConnected()) {
                    this.callIntegration.setActive();
                } else {
                    this.callIntegration.setInitialized();
                }
            }
            case REJECTED, REJECTED_RACED, TERMINATED_DECLINED_OR_BUSY -> {
                if (isInitiator()) {
                    this.callIntegration.busy();
                } else {
                    this.callIntegration.rejected();
                }
            }
            case TERMINATED_SUCCESS -> this.callIntegration.success();
            case ACCEPTED -> this.callIntegration.accepted();
            case RETRACTED, RETRACTED_RACED, TERMINATED_CANCEL_OR_TIMEOUT ->
                    this.callIntegration.retracted();
            case TERMINATED_CONNECTIVITY_ERROR,
                    TERMINATED_APPLICATION_FAILURE,
                    TERMINATED_SECURITY_ERROR ->
                    this.callIntegration.error();
            default ->
                    throw new IllegalStateException(String.format("%s is not handled", this.state));
        }
    }

    public ContentAddition getPendingContentAddition() {
        return this.incomingContentAdd;
    }

    private void setSessionMedia(final Set<Media> media) {
        if (media.isEmpty() || media.equals(this.sessionMedia)) {
            return;
        }
        this.sessionMedia = ImmutableSet.copyOf(media);
        this.callIntegration.setAudioDeviceWhenAvailable(
                CallIntegration.initialAudioDevice(this.sessionMedia));
        updateEndUserState();
    }

    public Set<Media> getMedia() {
        final State current = getState();
        if (current == State.NULL) {
            if (isInitiator()) {
                return Preconditions.checkNotNull(
                        this.proposedMedia, "RTP connection has not been initialized properly");
            }
            throw new IllegalStateException("RTP connection has not been initialized yet");
        }
        if (Arrays.asList(State.PROPOSED, State.PROCEED).contains(current)) {
            return Preconditions.checkNotNull(
                    this.proposedMedia, "RTP connection has not been initialized properly");
        }
        if (this.sessionMedia != null) {
            return this.sessionMedia;
        } else if (isTerminated()) {
            return this.proposedMedia != null ? this.proposedMedia : Collections.emptySet();
        } else {
            return Preconditions.checkNotNull(
                    this.proposedMedia, "RTP connection has not been initialized properly");
        }
    }

    public boolean addMedia(final Media media) {
        final Set<Media> currentMedia = getMedia();
        if (currentMedia.contains(media)) {
            throw new IllegalStateException(String.format("%s has already been proposed", media));
        }
        Log.d(Config.LOGTAG, "adding media: " + media);
        return webRTCWrapper.addTrack(media);
    }

    public synchronized void acceptCall() {
        switch (this.state) {
            case PROPOSED -> {
                cancelRingingTimeout();
                acceptCallFromProposed();
            }
            case ACCEPTED ->
                    Log.w(
                            Config.LOGTAG,
                            id.account.getJid().asBareJid()
                                    + ": the call has already been accepted  with another client."
                                    + " UI was just lagging behind");
            case PROCEED, SESSION_ACCEPTED ->
                    Log.w(
                            Config.LOGTAG,
                            id.account.getJid().asBareJid()
                                    + ": the call has already been accepted. user probably double"
                                    + " tapped the UI");
            default -> throw new IllegalStateException("Can not accept call from " + this.state);
        }
    }

    public synchronized void rejectCall() {
        if (isTerminated()) {
            Log.w(
                    Config.LOGTAG,
                    id.account.getJid().asBareJid()
                            + ": received rejectCall() when session has already been terminated."
                            + " nothing to do");
            return;
        }
        switch (this.state) {
            case PROPOSED -> rejectCallFromProposed();
            default -> throw new IllegalStateException("Can not reject call from " + this.state);
        }
    }

    public synchronized void integrationFailure() {
        final var state = getState();
        if (state == State.PROPOSED) {
            Log.e(
                    Config.LOGTAG,
                    id.account.getJid().asBareJid()
                            + ": failed call integration in state proposed");
            rejectCallFromProposed();
        } else if (state == State.SESSION_INITIALIZED) {
            Log.e(Config.LOGTAG, id.account.getJid().asBareJid() + ": failed call integration");
            this.webRTCWrapper.close();
            sendSessionTerminate(new Reason.FailedApplication(), "CallIntegration failed");
        } else {
            throw new IllegalStateException(
                    String.format("Can not fail integration in state %s", state));
        }
    }

    public synchronized void endCall() {
        if (isTerminated()) {
            Log.w(
                    Config.LOGTAG,
                    id.account.getJid().asBareJid()
                            + ": received endCall() when session has already been terminated."
                            + " nothing to do");
            return;
        }
        if (isInState(State.PROPOSED) && isResponder()) {
            rejectCallFromProposed();
            return;
        }
        if (isInState(State.PROCEED)) {
            if (isInitiator()) {
                retractFromProceed();
            } else {
                rejectCallFromProceed();
            }
            return;
        }
        if (isInitiator()
                && isInState(State.SESSION_INITIALIZED, State.SESSION_INITIALIZED_PRE_APPROVED)) {
            this.webRTCWrapper.close();
            sendSessionTerminate(new Reason.Cancel());
            return;
        }
        if (isInState(State.SESSION_INITIALIZED_PRE_APPROVED, State.SESSION_ACCEPTED)) {
            this.webRTCWrapper.close();
            sendSessionTerminate(new Reason.Success());
            return;
        }
        if (isInState(
                State.TERMINATED_APPLICATION_FAILURE,
                State.TERMINATED_CONNECTIVITY_ERROR,
                State.TERMINATED_DECLINED_OR_BUSY)) {
            Log.d(
                    Config.LOGTAG,
                    "ignoring request to end call because already in state " + this.state);
            return;
        }
        throw new IllegalStateException(
                "called 'endCall' while in state " + this.state + ". isInitiator=" + isInitiator());
    }

    private void retractFromProceed() {
        Log.d(Config.LOGTAG, "retract from proceed");
        glue("EndCall", g -> g.endCall(id.sessionId, "cancel"), null);
        closeTransitionLogFinish(State.RETRACTED_RACED);
    }

    private void closeTransitionLogFinish(final State state) {
        this.webRTCWrapper.close();
        transitionOrThrow(state);
        writeLogMessage(state);
        finish();
    }

    private void setupWebRTC(
            final Set<Media> media,
            final CallHandler.IceSet iceServers,
            final boolean trickle)
            throws WebRTCWrapper.InitializationException {
        this.id
                .account
                .getXmppConnection()
                .getManager(JingleManager.class)
                .ensureConnectionIsRegistered(this);
        this.webRTCWrapper.setup(this.xmppConnectionService);
        final var appSettings = new AppSettings(xmppConnectionService.getApplicationContext());
        this.webRTCWrapper.initializePeerConnection(
                media,
                iceServers.servers(),
                trickle,
                iceServers.useRelay(appSettings.isUseRelays()));
        this.webRTCWrapper.setMicrophoneEnabledOrThrow(true);
    }

    private void acceptCallFromProposed() {
        transitionOrThrow(State.PROCEED);
        xmppConnectionService.getNotificationService().cancelIncomingCallNotification();
        this.callIntegration.startAudioRouting();
        glue("AcceptCall", g -> g.acceptCall(id.sessionId), this::glueFailed);
        final String offer = this.heldOffer;
        if (offer != null) {
            this.heldOffer = null;
            receiveOffer(offer);
        }
    }

    private void rejectCallFromProposed() {
        transitionOrThrow(State.REJECTED);
        writeLogMessageMissed();
        xmppConnectionService.getNotificationService().cancelIncomingCallNotification();
        glue("EndCall", g -> g.endCall(id.sessionId, "decline"), null);
        finish();
    }

    private void rejectCallFromProceed() {
        glue("EndCall", g -> g.endCall(id.sessionId, "decline"), null);
        closeTransitionLogFinish(State.REJECTED_RACED);
    }

    @Override
    protected synchronized boolean transition(final State target, final Runnable runnable) {
        if (super.transition(target, runnable)) {
            updateEndUserState();
            updateOngoingCallNotification();
            return true;
        } else {
            return false;
        }
    }

    @Override
    public void onIceCandidate(final IceCandidate iceCandidate) {
        final String json;
        try {
            json =
                    new JSONObject()
                            .put("candidate", iceCandidate.sdp)
                            .put("mid", Strings.nullToEmpty(iceCandidate.sdpMid))
                            .put("mLineIndex", iceCandidate.sdpMLineIndex)
                            .put("ufrag", "")
                            .toString();
        } catch (final JSONException e) {
            Log.d(Config.LOGTAG, "ignoring (not sending) candidate: " + iceCandidate, e);
            return;
        }
        Log.d(Config.LOGTAG, "sending candidate: " + iceCandidate);
        glue("AddCallCandidate", g -> g.addCallCandidate(id.sessionId, json), null);
    }

    @Override
    public void onConnectionChange(final PeerConnection.PeerConnectionState newState) {
        Log.d(
                Config.LOGTAG,
                id.account.getJid().asBareJid() + ": PeerConnectionState changed to " + newState);
        this.stateHistory.add(newState);
        if (newState == PeerConnection.PeerConnectionState.CONNECTED) {
            this.sessionDuration.start();
            updateOngoingCallNotification();
            if (!this.peerInfoRequested) {
                this.peerInfoRequested = true;
                glue("DiscoInfo", g -> g.discoInfo(id.with.toString(), ""), this::peerInfo);
            }
        } else if (this.sessionDuration.isRunning()) {
            this.sessionDuration.stop();
            updateOngoingCallNotification();
        }

        final boolean neverConnected =
                !this.stateHistory.contains(PeerConnection.PeerConnectionState.CONNECTED);

        if (newState == PeerConnection.PeerConnectionState.FAILED) {
            if (neverConnected) {
                if (isTerminated()) {
                    Log.d(
                            Config.LOGTAG,
                            id.account.getJid().asBareJid()
                                    + ": not sending session-terminate after connectivity error"
                                    + " because session is already in state "
                                    + this.state);
                    return;
                }
                webRTCWrapper.execute(this::closeWebRTCSessionAfterFailedConnection);
                return;
            } else {
                this.restartIce();
            }
        }
        updateEndUserState();
    }

    private void peerInfo(final ResultHandler.Result result) {
        if (!result.ok()) {
            BisatLog.d("call_peer_info_failed", "with", id.with, "code", result.error().code());
            return;
        }
        final InfoQuery info;
        try {
            info = RoomHandler.infoQuery(new JSONObject(result.value()));
        } catch (final JSONException e) {
            BisatLog.w("glue_result_bad", "with", id.with, "op", result.op());
            return;
        }
        id.account.getXmppConnection().getManager(DiscoManager.class).put(id.with, info);
        fireStateUpdate();
    }

    private void restartIce() {
        this.stateHistory.clear();
        this.webRTCWrapper.restartIceAsync();
    }

    @Override
    public void onRenegotiationNeeded() {
        this.webRTCWrapper.execute(this::renegotiate);
    }

    private synchronized void renegotiate() {
        final org.webrtc.SessionDescription offer;
        try {
            offer = this.webRTCWrapper.setLocalDescription(false).get();
        } catch (final Exception e) {
            final Throwable cause = Throwables.getRootCause(e);
            webRTCWrapper.close();
            if (isTerminated()) {
                Log.d(
                        Config.LOGTAG,
                        "failed to renegotiate. session was already terminated",
                        cause);
                return;
            }
            Log.d(Config.LOGTAG, "failed to renegotiate. sending session-terminate", cause);
            sendSessionTerminate(new Reason.FailedApplication(), cause.getMessage());
            return;
        }
        Log.d(
                Config.LOGTAG,
                id.getAccount().getJid().asBareJid()
                        + ": renegotiate. SignalingState="
                        + this.webRTCWrapper.getSignalingState());
        glue(
                "RenegotiateCall",
                g -> g.renegotiateCall(id.sessionId, offer.description),
                this::glueFailed);
        webRTCWrapper.setIsReadyToReceiveIceCandidates(true);
    }

    private void closeWebRTCSessionAfterFailedConnection() {
        this.webRTCWrapper.close();
        synchronized (this) {
            if (isTerminated()) {
                Log.d(
                        Config.LOGTAG,
                        id.account.getJid().asBareJid()
                                + ": no need to send session-terminate after failed connection."
                                + " Other party already did");
                return;
            }
            sendSessionTerminate(new Reason.ConnectivityError());
        }
    }

    public boolean zeroDuration() {
        return this.sessionDuration.elapsed(TimeUnit.NANOSECONDS) <= 0;
    }

    public long getCallDuration() {
        return this.sessionDuration.elapsed(TimeUnit.MILLISECONDS);
    }

    @Override
    public CallIntegration getCallIntegration() {
        return this.callIntegration;
    }

    public boolean isMicrophoneEnabled() {
        return webRTCWrapper.isMicrophoneEnabled();
    }

    public boolean setMicrophoneEnabled(final boolean enabled) {
        return webRTCWrapper.setMicrophoneEnabledOrThrow(enabled);
    }

    public boolean isVideoEnabled() {
        return webRTCWrapper.isVideoEnabled();
    }

    public void setVideoEnabled(final boolean enabled) {
        webRTCWrapper.setVideoEnabled(enabled);
    }

    public boolean isCameraSwitchable() {
        return webRTCWrapper.isCameraSwitchable();
    }

    public boolean isFrontCamera() {
        return webRTCWrapper.isFrontCamera();
    }

    public ListenableFuture<Boolean> switchCamera() {
        return webRTCWrapper.switchCamera();
    }

    @Override
    public synchronized void onCallIntegrationShowIncomingCallUi() {
        if (isTerminated()) {
            Log.w(
                    Config.LOGTAG,
                    "CallIntegration requested incoming call UI but session was already"
                            + " terminated");
            return;
        }
        if (!isInState(State.PROPOSED, State.SESSION_INITIALIZED)) {
            Log.d(Config.LOGTAG, "CallIntegration requested incoming call UI in state " + state);
            return;
        }
        xmppConnectionService.getNotificationService().startRinging(id, getMedia());
    }

    @Override
    public void onCallIntegrationDisconnect() {
        Log.d(Config.LOGTAG, "a phone call has just been started. killing jingle rtp connections");
        if (Arrays.asList(State.PROPOSED, State.SESSION_INITIALIZED).contains(this.state)) {
            rejectCall();
        } else {
            endCall();
        }
    }

    @Override
    public void onCallIntegrationReject() {
        Log.d(Config.LOGTAG, "rejecting call from system notification / call integration");
        try {
            rejectCall();
        } catch (final IllegalStateException e) {
            Log.w(Config.LOGTAG, "race condition on rejecting call from notification", e);
        }
    }

    @Override
    public void onCallIntegrationAnswer() {
        Log.d(Config.LOGTAG, "start activity to accept call from call integration");
        startCallScreen(RtpSessionActivity.ACTION_ACCEPT_CALL);
    }

    private void startCallScreen(final String action) {
        final Intent intent = new Intent(xmppConnectionService, RtpSessionActivity.class);
        intent.setAction(action);
        intent.putExtra(RtpSessionActivity.EXTRA_ACCOUNT, id.account.getJid().toString());
        intent.putExtra(RtpSessionActivity.EXTRA_WITH, id.with.toString());
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK);
        intent.putExtra(RtpSessionActivity.EXTRA_SESSION_ID, id.sessionId);
        xmppConnectionService.startActivity(intent);
    }

    @Override
    public void onCallIntegrationSilence() {
        xmppConnectionService.getNotificationService().stopSoundAndVibration();
    }

    @Override
    public void onCallIntegrationMicrophoneEnabled(final boolean enabled) {
        Log.d(Config.LOGTAG, "ignoring onCallIntegrationMicrophoneEnabled(" + enabled + ")");
    }

    @Override
    public void onAudioDeviceChanged(
            final CallIntegration.AudioDevice selectedAudioDevice,
            final Set<CallIntegration.AudioDevice> availableAudioDevices) {
        Log.d(
                Config.LOGTAG,
                "onAudioDeviceChanged(" + selectedAudioDevice + "," + availableAudioDevices + ")");
        xmppConnectionService.notifyJingleRtpConnectionUpdate(
                selectedAudioDevice, availableAudioDevices);
    }

    private void updateEndUserState() {
        final RtpEndUserState endUserState = getEndUserState();
        this.updateCallIntegrationState();
        xmppConnectionService.notifyJingleRtpConnectionUpdate(
                id.account, id.with, id.sessionId, endUserState);
    }

    private void updateOngoingCallNotification() {
        final State state = this.state;
        if (STATES_SHOWING_ONGOING_CALL.contains(state)) {
            if (Arrays.asList(State.PROPOSED, State.SESSION_INITIALIZED).contains(state)
                    && isResponder()) {
                Log.d(Config.LOGTAG, "do not set ongoing call during incoming call notification");
                xmppConnectionService.removeOngoingCall();
                return;
            }
            final boolean reconnecting;
            if (state == State.SESSION_ACCEPTED) {
                reconnecting =
                        getPeerConnectionStateAsEndUserState() == RtpEndUserState.RECONNECTING;
            } else {
                reconnecting = false;
            }
            xmppConnectionService.setOngoingCall(id, getMedia(), reconnecting);
        } else {
            xmppConnectionService.removeOngoingCall();
        }
    }

    private void discoverIceServers(final OnIceServersDiscovered onIceServersDiscovered) {
        final boolean accountHasProxy = !id.account.proxyUrl().isEmpty();
        glue(
                "IceServers",
                g -> keepIceSetId(g.iceServers()),
                result -> {
                    iceSetResultCame();
                    if (!result.ok()) {
                        BisatLog.d(
                                "ice_servers_failed",
                                "sid",
                                id.sessionId,
                                "code",
                                result.error().code());
                        onIceServersDiscovered.onIceServersDiscovered(
                                CallHandler.IceSet.none(accountHasProxy));
                        return;
                    }
                    onIceServersDiscovered.onIceServersDiscovered(
                            CallHandler.iceSet(result.value(), accountHasProxy));
                });
    }

    private synchronized String keepIceSetId(final String reqID) {
        this.iceSetId = reqID;
        return reqID;
    }

    private synchronized void iceSetResultCame() {
        this.iceSetResult = true;
        if (isTerminated()) {
            closeIceSet();
        }
    }

    private synchronized void closeIceSet() {
        if (iceSetClosed || !iceSetResult || iceSetId == null) {
            return;
        }
        iceSetClosed = true;
        final String reqID = iceSetId;
        glue("CloseIceServers", g -> g.closeIceServers(reqID), null);
    }

    @Override
    protected void terminateTransport() {
        this.webRTCWrapper.close();
    }

    @Override
    protected void finish() {
        if (isTerminated()) {
            this.cancelRingingTimeout();
            this.callIntegration.verifyDisconnected();
            this.webRTCWrapper.verifyClosed();
            closeIceSet();
            this.id
                    .account
                    .getXmppConnection()
                    .getManager(JingleManager.class)
                    .setTerminalSessionState(id, getEndUserState(), getMedia());
            super.finish();
        } else {
            throw new IllegalStateException(
                    String.format("Unable to call finish from %s", this.state));
        }
    }

    private void writeLogMessage(final State state) {
        final long duration = getCallDuration();
        if (state == State.TERMINATED_SUCCESS
                || (state == State.TERMINATED_CONNECTIVITY_ERROR && duration > 0)) {
            writeLogMessageSuccess(duration);
        } else {
            writeLogMessageMissed();
        }
    }

    private void writeLogMessageSuccess(final long duration) {
        this.message.setBody(new RtpSessionStatus(true, duration).toString());
        this.writeMessage();
    }

    private void writeLogMessageMissed() {
        this.message.setBody(new RtpSessionStatus(false, 0).toString());
        this.writeMessage();
    }

    private void writeMessage() {
        final Conversational conversational = message.getConversation();
        if (conversational instanceof Conversation) {
            ((Conversation) conversational).add(this.message);
            xmppConnectionService.createMessageAsync(message);
            xmppConnectionService.updateConversationUi();
        } else {
            throw new IllegalStateException("Somehow the conversation in a message was a stub");
        }
    }

    public Optional<VideoTrack> getLocalVideoTrack() {
        return webRTCWrapper.getLocalVideoTrack();
    }

    public Optional<VideoTrack> getRemoteVideoTrack() {
        return webRTCWrapper.getRemoteVideoTrack();
    }

    public EglBase.Context getEglBaseContext() {
        return webRTCWrapper.getEglBaseContext();
    }

    public void setProposedMedia(final Set<Media> media) {
        this.proposedMedia = media;
        this.callIntegration.setVideoState(
                Media.audioOnly(media)
                        ? VideoProfile.STATE_AUDIO_ONLY
                        : VideoProfile.STATE_BIDIRECTIONAL);
        this.callIntegration.setInitialAudioDevice(CallIntegration.initialAudioDevice(media));
    }

    public void fireStateUpdate() {
        final RtpEndUserState endUserState = getEndUserState();
        xmppConnectionService.notifyJingleRtpConnectionUpdate(
                id.account, id.with, id.sessionId, endUserState);
    }

    public boolean isSwitchToVideoAvailable() {
        final boolean prerequisite =
                Media.audioOnly(getMedia())
                        && Arrays.asList(RtpEndUserState.CONNECTED, RtpEndUserState.RECONNECTING)
                                .contains(getEndUserState());
        return prerequisite && remoteHasVideoFeature();
    }

    private boolean remoteHasVideoFeature() {
        return remoteHasFeature(Namespace.JINGLE_FEATURE_VIDEO);
    }

    private boolean remoteHasSdpOfferAnswer() {
        return remoteHasFeature(Namespace.SDP_OFFER_ANSWER);
    }

    @Override
    public Jid getWith() {
        return id.with;
    }

    @Override
    public String getSessionId() {
        return id.sessionId;
    }

    private interface OnIceServersDiscovered {
        void onIceServersDiscovered(CallHandler.IceSet iceServers);
    }
}
