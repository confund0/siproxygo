package com.siproxygo.xmpp.manager;

import android.content.pm.PackageManager;
import android.telecom.TelecomManager;
import android.telecom.VideoProfile;
import android.util.Log;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import com.google.common.base.Objects;
import com.google.common.base.Optional;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.siproxygo.AppSettings;
import com.siproxygo.Config;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Contact;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Conversational;
import com.siproxygo.entities.Message;
import com.siproxygo.entities.RtpSessionStatus;
import com.siproxygo.services.CallIntegration;
import com.siproxygo.services.CallIntegrationConnectionService;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.utils.CryptoHelper;
import com.siproxygo.utils.NetworkManager;
import com.siproxygo.utils.PermissionUtils;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.xmpp.jingle.AbstractJingleConnection;
import com.siproxygo.xmpp.jingle.JingleRtpConnection;
import com.siproxygo.xmpp.jingle.Media;
import com.siproxygo.xmpp.jingle.OngoingRtpSession;
import com.siproxygo.xmpp.jingle.RtpEndUserState;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;

public class JingleManager extends AbstractManager {
    public static final ScheduledExecutorService SCHEDULED_EXECUTOR_SERVICE =
            Executors.newSingleThreadScheduledExecutor();
    private final HashMap<RtpSessionProposal, DeviceDiscoveryState> rtpSessionProposals =
            new HashMap<>();
    private final ConcurrentHashMap<AbstractJingleConnection.Id, AbstractJingleConnection>
            connections = new ConcurrentHashMap<>();

    private final Cache<PersistableSessionId, TerminatedRtpSession> terminatedSessions =
            CacheBuilder.newBuilder().expireAfterWrite(24, TimeUnit.HOURS).build();

    private final XmppConnectionService service;

    public JingleManager(final XmppConnectionService service, final XmppConnection connection) {
        super(service.getApplicationContext(), connection);
        this.service = service;
    }

    public void callAccepted(final Jid from, final String sessionId) {
        final var account = getAccount();
        synchronized (rtpSessionProposals) {
            final RtpSessionProposal proposal =
                    getRtpSessionProposal(from.asBareJid(), sessionId);
            if (proposal == null) {
                Log.d(
                        Config.LOGTAG,
                        account.getJid().asBareJid()
                                + ": no rtp session ("
                                + sessionId
                                + ") proposal found for "
                                + from
                                + " to deliver proceed");
                return;
            }
            rtpSessionProposals.remove(proposal);
            final var id = AbstractJingleConnection.Id.of(account, from, sessionId);
            final JingleRtpConnection rtpConnection =
                    new JingleRtpConnection(
                            this.service, id, account.getJid(), proposal.callIntegration);
            rtpConnection.setProposedMedia(proposal.media);
            this.connections.put(id, rtpConnection);
            rtpConnection.transitionOrThrow(AbstractJingleConnection.State.PROPOSED);
            rtpConnection.receiveAccepted();
        }
    }

    public void incomingCall(
            final Jid from,
            final String sessionId,
            final Set<Media> media,
            final long timestamp,
            final String replaces) {
        final var account = getAccount();
        final var id = AbstractJingleConnection.Id.of(account, from, sessionId);
        if (findRtpConnection(sessionId) != null
                || terminatedSessions.asMap().containsKey(PersistableSessionId.of(id))) {
            Log.d(Config.LOGTAG, account.getJid().asBareJid() + ": known call " + sessionId);
            return;
        }
        if (media.isEmpty() || media.contains(Media.UNKNOWN) || !callsAllowed()) {
            Log.d(
                    Config.LOGTAG,
                    account.getJid().asBareJid() + ": unable to react to call with " + media);
            return;
        }
        final boolean replacing = !replaces.isEmpty();
        final boolean stranger = !replacing && isWithStrangerAndStrangerNotificationsAreOff(id.with);
        if (!replacing && (isBusy(service.getAccounts()) || stranger)) {
            writeLogMissedIncoming(id.with.asBareJid(), sessionId, null, timestamp, stranger);
            if (stranger) {
                Log.d(
                        Config.LOGTAG,
                        account.getJid().asBareJid() + ": ignoring call from stranger " + id.with);
                return;
            }
            if (account.activeDevicesWithRtpCapability() == 0) {
                connection.call("EndCall", glue -> glue.endCall(sessionId, "busy"), null);
            }
            return;
        }
        final JingleRtpConnection rtpConnection = new JingleRtpConnection(this.service, id, from);
        this.connections.put(id, rtpConnection);
        rtpConnection.setProposedMedia(ImmutableSet.copyOf(media));
        if (replacing && hasCallPermissions(media)) {
            Log.d(
                    Config.LOGTAG,
                    account.getJid().asBareJid() + ": call " + sessionId + " replaces " + replaces);
            rtpConnection.acceptReplacing(timestamp);
        } else {
            rtpConnection.receivePropose(timestamp);
        }
        addNewIncomingCall(rtpConnection);
    }

    private boolean hasCallPermissions(final Set<Media> media) {
        for (final String permission :
                PermissionUtils.rtpPermissions(media.contains(Media.VIDEO))) {
            if (ContextCompat.checkSelfPermission(context, permission)
                    != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    public void missedCall(
            final Jid from,
            final String sessionId,
            final long timestamp,
            final boolean elsewhere,
            final boolean accepted) {
        final Conversation conversation =
                this.service.findOrCreateConversation(getAccount(), from.asBareJid(), false, false);
        if (conversation.findRtpSession(sessionId, Message.STATUS_RECEIVED) != null) {
            Log.d(Config.LOGTAG, getAccount().getJid().asBareJid() + ": known call " + sessionId);
            return;
        }
        final Message message =
                new Message(
                        conversation, Message.STATUS_RECEIVED, Message.TYPE_RTP_SESSION, sessionId);
        message.setBody(new RtpSessionStatus(accepted, 0).toString());
        message.setTime(timestamp);
        message.setCounterpart(from.asBareJid());
        message.setCarbon(elsewhere);
        if (!elsewhere) {
            message.markUnread();
        }
        writeMessage(message);
        if (elsewhere || isWithStrangerAndStrangerNotificationsAreOff(from)) {
            return;
        }
        this.service.getNotificationService().pushMissedCallNow(message);
    }

    public void acceptedElsewhere(final String sessionId) {
        for (final Conversation conversation : this.service.getConversations()) {
            if (conversation.getAccount() != getAccount()) {
                continue;
            }
            final Message previousBusy =
                    conversation.findRtpSession(sessionId, Message.STATUS_RECEIVED);
            if (previousBusy != null) {
                previousBusy.setBody(new RtpSessionStatus(true, 0).toString());
                previousBusy.setTime(System.currentTimeMillis());
                this.service.updateMessage(previousBusy, true);
                this.service.getNotificationService().clearMissedCall(previousBusy);
                return;
            }
        }
        Log.d(Config.LOGTAG, getAccount().getJid().asBareJid() + ": no call " + sessionId);
    }

    public JingleRtpConnection findRtpConnection(final String sessionId) {
        for (final var connection : this.connections.values()) {
            if (connection instanceof JingleRtpConnection rtpConnection
                    && connection.getId().sessionId.equals(sessionId)) {
                return rtpConnection;
            }
        }
        return null;
    }

    private void addNewIncomingCall(final JingleRtpConnection rtpConnection) {
        if (rtpConnection.isTerminated()) {
            Log.d(
                    Config.LOGTAG,
                    "skip call integration because something must have gone during initiate");
            return;
        }
        if (CallIntegrationConnectionService.addNewIncomingCall(context, rtpConnection.getId())) {
            return;
        }
        rtpConnection.integrationFailure();
    }

    private boolean callsAllowed() {
        final var account = getAccount();
        return !account.isOnion() && account.isCallsOn();
    }

    private boolean isBusy() {
        for (final AbstractJingleConnection connection : this.connections.values()) {
            if (connection instanceof JingleRtpConnection rtpConnection) {
                if (connection.isTerminated() && rtpConnection.getCallIntegration().isDestroyed()) {
                    continue;
                }
                return true;
            }
        }
        synchronized (this.rtpSessionProposals) {
            return this.rtpSessionProposals.containsValue(DeviceDiscoveryState.DISCOVERED)
                    || this.rtpSessionProposals.containsValue(DeviceDiscoveryState.SEARCHING)
                    || this.rtpSessionProposals.containsValue(
                            DeviceDiscoveryState.SEARCHING_ACKNOWLEDGED);
        }
    }

    public static boolean isBusy(final Collection<Account> accounts) {
        for (final var account : accounts) {
            final var manager = account.getXmppConnection().getManager(JingleManager.class);
            if (manager.isBusy()) {
                return true;
            }
        }
        return false;
    }

    public boolean hasJingleRtpConnection() {
        for (final var connection : this.connections.values()) {
            if (connection instanceof JingleRtpConnection rtpConnection) {
                if (rtpConnection.isTerminated()) {
                    continue;
                }
                return true;
            }
        }
        return false;
    }

    private boolean hasMatchingRtpSession(final Jid with, final Set<Media> media) {
        for (final var connection : this.connections.values()) {
            if (connection instanceof JingleRtpConnection rtpConnection) {
                if (rtpConnection.isTerminated()) {
                    continue;
                }
                if (rtpConnection.getId().with.asBareJid().equals(with.asBareJid())
                        && rtpConnection.getMedia().equals(media)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isWithStrangerAndStrangerNotificationsAreOff(final Jid with) {
        final boolean notifyForStrangers = new AppSettings(context).isNotificationsFromStrangers();
        if (notifyForStrangers) {
            return false;
        }
        final Contact contact = getManager(RosterManager.class).getContact(with);
        return !contact.showInContactList();
    }

    public static ScheduledFuture<?> schedule(
            final Runnable runnable, final long delay, final TimeUnit timeUnit) {
        return SCHEDULED_EXECUTOR_SERVICE.schedule(runnable, delay, timeUnit);
    }

    private RtpSessionProposal getRtpSessionProposal(final Jid from, final String sessionId) {
        for (RtpSessionProposal rtpSessionProposal : rtpSessionProposals.keySet()) {
            if (rtpSessionProposal.sessionId.equals(sessionId)
                    && rtpSessionProposal.with.equals(from)) {
                return rtpSessionProposal;
            }
        }
        return null;
    }

    private void writeLogMissedOutgoing(
            final Jid with, final String sessionId, final String serverMsgId, long timestamp) {
        final Conversation conversation =
                this.service.findOrCreateConversation(getAccount(), with.asBareJid(), false, false);
        final Message message =
                new Message(conversation, Message.STATUS_SEND, Message.TYPE_RTP_SESSION, sessionId);
        message.setBody(new RtpSessionStatus(false, 0).toString());
        message.setServerMsgId(serverMsgId);
        message.setTime(timestamp);
        writeMessage(message);
    }

    private void writeLogMissedIncoming(
            final Jid with,
            final String sessionId,
            final String serverMsgId,
            final long timestamp,
            final boolean stranger) {
        final Conversation conversation =
                this.service.findOrCreateConversation(getAccount(), with.asBareJid(), false, false);
        if (conversation.findRtpSession(sessionId, Message.STATUS_RECEIVED) != null) {
            Log.d(Config.LOGTAG, getAccount().getJid().asBareJid() + ": known call " + sessionId);
            return;
        }
        final Message message =
                new Message(
                        conversation, Message.STATUS_RECEIVED, Message.TYPE_RTP_SESSION, sessionId);
        message.setBody(new RtpSessionStatus(false, 0).toString());
        message.setServerMsgId(serverMsgId);
        message.setTime(timestamp);
        message.setCounterpart(with);
        writeMessage(message);
        if (stranger) {
            return;
        }
        this.service.getNotificationService().pushMissedCallNow(message);
    }

    private void writeMessage(final Message message) {
        final Conversational conversational = message.getConversation();
        if (conversational instanceof Conversation c) {
            c.add(message);
            this.getDatabase().createMessage(message);
            this.service.updateConversationUi();
        } else {
            throw new IllegalStateException("Somehow the conversation in a message was a stub");
        }
    }

    public Optional<OngoingRtpSession> getOngoingRtpConnection(final Contact contact) {
        for (final var entry : this.connections.entrySet()) {
            if (entry.getValue() instanceof JingleRtpConnection jingleRtpConnection) {
                final AbstractJingleConnection.Id id = entry.getKey();
                if (id.account == contact.getAccount()
                        && id.with.asBareJid().equals(contact.getAddress().asBareJid())) {
                    return Optional.of(jingleRtpConnection);
                }
            }
        }
        synchronized (this.rtpSessionProposals) {
            for (final var entry : this.rtpSessionProposals.entrySet()) {
                final RtpSessionProposal proposal = entry.getKey();
                if (contact.getAddress().asBareJid().equals(proposal.with)) {
                    final DeviceDiscoveryState preexistingState = entry.getValue();
                    if (preexistingState != null
                            && preexistingState != DeviceDiscoveryState.FAILED) {
                        return Optional.of(proposal);
                    }
                }
            }
        }
        return Optional.absent();
    }

    public JingleRtpConnection getOngoingRtpConnection() {
        for (final AbstractJingleConnection jingleConnection : this.connections.values()) {
            if (jingleConnection instanceof JingleRtpConnection jingleRtpConnection) {
                if (jingleRtpConnection.isTerminated()) {
                    continue;
                }
                return jingleRtpConnection;
            }
        }
        return null;
    }

    public void finishConnectionOrThrow(final AbstractJingleConnection connection) {
        final AbstractJingleConnection.Id id = connection.getId();
        if (this.connections.remove(id) == null) {
            throw new IllegalStateException(
                    String.format("Unable to finish connection with id=%s", id));
        }
        this.service.updateConversationUi();
    }

    public boolean fireJingleRtpConnectionStateUpdates() {
        for (final AbstractJingleConnection connection : this.connections.values()) {
            if (connection instanceof JingleRtpConnection jingleRtpConnection) {
                if (jingleRtpConnection.isTerminated()) {
                    continue;
                }
                jingleRtpConnection.fireStateUpdate();
                return true;
            }
        }
        return false;
    }

    public void retractSessionProposal(final Jid with) {
        synchronized (this.rtpSessionProposals) {
            RtpSessionProposal matchingProposal = null;
            for (final var proposal : this.rtpSessionProposals.keySet()) {
                if (with.asBareJid().equals(proposal.with)) {
                    matchingProposal = proposal;
                    break;
                }
            }
            if (matchingProposal != null) {
                retractSessionProposal(matchingProposal, false);
            }
        }
    }

    private void retractSessionProposal(final RtpSessionProposal rtpSessionProposal) {
        retractSessionProposal(rtpSessionProposal, true);
    }

    private void retractSessionProposal(
            final RtpSessionProposal rtpSessionProposal, final boolean refresh) {
        final var account = getAccount();
        Log.d(
                Config.LOGTAG,
                account.getJid().asBareJid()
                        + ": retracting rtp session proposal with "
                        + rtpSessionProposal.with);
        this.rtpSessionProposals.remove(rtpSessionProposal);
        rtpSessionProposal.callIntegration.retracted();
        if (refresh) {
            this.service.notifyJingleRtpConnectionUpdate(
                    account,
                    rtpSessionProposal.with,
                    rtpSessionProposal.sessionId,
                    RtpEndUserState.RETRACTED);
        }
        writeLogMissedOutgoing(
                rtpSessionProposal.with,
                rtpSessionProposal.sessionId,
                null,
                System.currentTimeMillis());
        cancelCall(rtpSessionProposal.sessionId);
    }

    private void cancelCall(final String sessionId) {
        this.connection.call("EndCall", g -> g.endCall(sessionId, "cancel"), null);
    }

    public @Nullable RtpSessionProposal proposeJingleRtpSession(
            final Jid with, final Set<Media> media) {
        final var account = getAccount();
        synchronized (this.rtpSessionProposals) {
            for (final var entry : this.rtpSessionProposals.entrySet()) {
                final RtpSessionProposal proposal = entry.getKey();
                if (with.asBareJid().equals(proposal.with)) {
                    final DeviceDiscoveryState preexistingState = entry.getValue();
                    if (preexistingState != null
                            && preexistingState != DeviceDiscoveryState.FAILED) {
                        final RtpEndUserState endUserState = preexistingState.toEndUserState();
                        this.service.notifyJingleRtpConnectionUpdate(
                                account, with, proposal.sessionId, endUserState);
                        return proposal;
                    }
                }
            }
            if (isBusy(this.service.getAccounts())) {
                if (hasMatchingRtpSession(with, media)) {
                    Log.d(
                            Config.LOGTAG,
                            "ignoring request to propose jingle session because the other party"
                                    + " already created one for us");
                    return null;
                }
                throw new IllegalStateException(
                        "There is already a running RTP session. This should have been caught by"
                                + " the UI");
            }
            final CallIntegration callIntegration = new CallIntegration(context);
            callIntegration.setVideoState(
                    Media.audioOnly(media)
                            ? VideoProfile.STATE_AUDIO_ONLY
                            : VideoProfile.STATE_BIDIRECTIONAL);
            callIntegration.setAddress(
                    CallIntegration.address(with.asBareJid()), TelecomManager.PRESENTATION_ALLOWED);
            final var contact = account.getRoster().getContact(with);
            callIntegration.setCallerDisplayName(
                    contact.getDisplayName(), TelecomManager.PRESENTATION_ALLOWED);
            callIntegration.setInitialized();
            callIntegration.setInitialAudioDevice(CallIntegration.initialAudioDevice(media));
            callIntegration.startAudioRouting();
            final RtpSessionProposal proposal =
                    RtpSessionProposal.of(with.asBareJid(), media, callIntegration);
            callIntegration.setCallback(new ProposalStateCallback(proposal));
            this.rtpSessionProposals.put(proposal, DeviceDiscoveryState.SEARCHING);
            this.service.notifyJingleRtpConnectionUpdate(
                    account, proposal.with, proposal.sessionId, RtpEndUserState.FINDING_DEVICE);
            final boolean triggerTimeout =
                    Config.JINGLE_MESSAGE_INIT_STRICT_DEVICE_TIMEOUT
                            || contact.mutualPresenceSubscription();
            SCHEDULED_EXECUTOR_SERVICE.schedule(
                    () -> {
                        synchronized (rtpSessionProposals) {
                            final var currentProposalState = rtpSessionProposals.get(proposal);
                            Log.d(
                                    Config.LOGTAG,
                                    "proposal state after timeout " + currentProposalState);
                            if (triggerTimeout
                                    && Arrays.asList(
                                                    DeviceDiscoveryState.SEARCHING,
                                                    DeviceDiscoveryState.SEARCHING_ACKNOWLEDGED)
                                            .contains(currentProposalState)) {
                                deviceDiscoveryTimeout(account, proposal);
                            }
                        }
                    },
                    Config.DEVICE_DISCOVERY_TIMEOUT,
                    TimeUnit.MILLISECONDS);
            this.sendSessionProposal(proposal);
            return proposal;
        }
    }

    private void deviceDiscoveryTimeout(final Account account, final RtpSessionProposal proposal) {
        final RtpEndUserState endUserState;
        if (new NetworkManager(this.context).getHint() == NetworkManager.Hint.ACTIVE) {
            endUserState = RtpEndUserState.CONNECTIVITY_ERROR;
        } else {
            endUserState = RtpEndUserState.NO_INTERNET;
        }
        Log.d(Config.LOGTAG, "call proposal still in device discovery state after timeout");
        setTerminalSessionState(proposal, endUserState);

        rtpSessionProposals.remove(proposal);
        proposal.callIntegration.error();
        writeLogMissedOutgoing(proposal.with, proposal.sessionId, null, System.currentTimeMillis());
        this.service.notifyJingleRtpConnectionUpdate(
                account, proposal.with, proposal.sessionId, endUserState);
        cancelCall(proposal.sessionId);
    }

    public Optional<RtpSessionProposal> matchingProposal(final Jid with) {
        synchronized (this.rtpSessionProposals) {
            for (final var entry : this.rtpSessionProposals.entrySet()) {
                final RtpSessionProposal proposal = entry.getKey();
                if (with.asBareJid().equals(proposal.with)) {
                    return Optional.of(proposal);
                }
            }
        }
        return Optional.absent();
    }

    public boolean hasMatchingProposal(final Jid with) {
        synchronized (this.rtpSessionProposals) {
            for (final var entry : this.rtpSessionProposals.entrySet()) {
                final var state = entry.getValue();
                final RtpSessionProposal proposal = entry.getKey();
                if (with.asBareJid().equals(proposal.with)) {
                    final RtpEndUserState endUserState = state.toEndUserState();
                    this.service.notifyJingleRtpConnectionUpdate(
                            getAccount(), proposal.with, proposal.sessionId, endUserState);
                    return true;
                }
            }
        }
        return false;
    }

    public void notifyRebound() {
        for (final AbstractJingleConnection connection : this.connections.values()) {
            connection.notifyRebound();
        }
    }

    public WeakReference<JingleRtpConnection> findJingleRtpConnection(
            final Jid with, final String sessionId) {
        final AbstractJingleConnection.Id id =
                AbstractJingleConnection.Id.of(getAccount(), with, sessionId);
        final AbstractJingleConnection connection = connections.get(id);
        if (connection instanceof JingleRtpConnection) {
            return new WeakReference<>((JingleRtpConnection) connection);
        }
        return null;
    }

    public void updateProposedSessionDiscovered(
            final Jid from, final String sessionId, final DeviceDiscoveryState target) {
        synchronized (this.rtpSessionProposals) {
            final RtpSessionProposal sessionProposal =
                    getRtpSessionProposal(from.asBareJid(), sessionId);
            final DeviceDiscoveryState currentState =
                    sessionProposal == null ? null : rtpSessionProposals.get(sessionProposal);
            if (currentState == null) {
                Log.d(
                        Config.LOGTAG,
                        "unable to find session proposal for session id "
                                + sessionId
                                + " target="
                                + target);
                return;
            }
            if (currentState == DeviceDiscoveryState.DISCOVERED) {
                Log.d(
                        Config.LOGTAG,
                        "session proposal already at discovered. not going to fall back");
                return;
            }

            Log.d(
                    Config.LOGTAG,
                    getAccount().getJid().asBareJid()
                            + ": flagging session "
                            + sessionId
                            + " as "
                            + target);

            final RtpEndUserState endUserState = target.toEndUserState();

            if (target == DeviceDiscoveryState.FAILED) {
                proposalFailed(sessionProposal, endUserState);
                return;
            }

            this.rtpSessionProposals.put(sessionProposal, target);

            if (endUserState == RtpEndUserState.RINGING) {
                sessionProposal.callIntegration.setDialing();
            }

            this.service.notifyJingleRtpConnectionUpdate(
                    getAccount(), sessionProposal.with, sessionProposal.sessionId, endUserState);
        }
    }

    public boolean proposalEnded(final String sessionId, final String reason) {
        synchronized (this.rtpSessionProposals) {
            for (final RtpSessionProposal proposal : this.rtpSessionProposals.keySet()) {
                if (proposal.sessionId.equals(sessionId)) {
                    switch (reason) {
                        case "connectivity-error" ->
                                proposalFailed(proposal, RtpEndUserState.CONNECTIVITY_ERROR);
                        case "expired" -> {
                            this.rtpSessionProposals.remove(proposal);
                            proposal.callIntegration.retracted();
                            this.service.notifyJingleRtpConnectionUpdate(
                                    getAccount(),
                                    proposal.with,
                                    proposal.sessionId,
                                    RtpEndUserState.RETRACTED);
                        }
                        default -> proposalDeclined(proposal, null, System.currentTimeMillis());
                    }
                    return true;
                }
            }
        }
        return false;
    }

    public void glueStopped() {
        synchronized (this.rtpSessionProposals) {
            for (final var proposal : ImmutableList.copyOf(this.rtpSessionProposals.keySet())) {
                proposalFailed(proposal, RtpEndUserState.CONNECTIVITY_ERROR);
            }
        }
        for (final AbstractJingleConnection connection : this.connections.values()) {
            if (connection instanceof JingleRtpConnection rtpConnection) {
                rtpConnection.glueStopped();
            }
        }
    }

    private void proposalDeclined(
            final RtpSessionProposal proposal, final String serverMsgId, final long timestamp) {
        setTerminalSessionState(proposal, RtpEndUserState.DECLINED_OR_BUSY);
        rtpSessionProposals.remove(proposal);
        proposal.callIntegration.busy();
        writeLogMissedOutgoing(proposal.with, proposal.sessionId, serverMsgId, timestamp);
        this.service.notifyJingleRtpConnectionUpdate(
                getAccount(), proposal.with, proposal.sessionId, RtpEndUserState.DECLINED_OR_BUSY);
    }

    private void proposalFailed(
            final RtpSessionProposal proposal, final RtpEndUserState endUserState) {
        Log.d(Config.LOGTAG, "removing session proposal after failure");
        setTerminalSessionState(proposal, endUserState);
        this.rtpSessionProposals.remove(proposal);
        proposal.getCallIntegration().error();
        this.service.notifyJingleRtpConnectionUpdate(
                getAccount(), proposal.with, proposal.sessionId, endUserState);
    }

    public void rejectRtpSession(final String sessionId) {
        for (final AbstractJingleConnection connection : this.connections.values()) {
            if (connection.getId().sessionId.equals(sessionId)) {
                if (connection instanceof JingleRtpConnection) {
                    try {
                        ((JingleRtpConnection) connection).rejectCall();
                        return;
                    } catch (final IllegalStateException e) {
                        Log.w(
                                Config.LOGTAG,
                                "race condition on rejecting call from notification",
                                e);
                    }
                }
            }
        }
    }

    public void endRtpSession(final String sessionId) {
        for (final AbstractJingleConnection connection : this.connections.values()) {
            if (connection.getId().sessionId.equals(sessionId)) {
                if (connection instanceof JingleRtpConnection jingleRtpConnection) {
                    jingleRtpConnection.endCall();
                }
            }
        }
    }

    public void failProceed(final Jid with, final String sessionId, final String message) {
        final var id = AbstractJingleConnection.Id.of(getAccount(), with, sessionId);
        final AbstractJingleConnection existingJingleConnection = connections.get(id);
        if (existingJingleConnection instanceof JingleRtpConnection jingleRtpConnection) {
            jingleRtpConnection.deliverFailedProceed(message);
        }
    }

    public void ensureConnectionIsRegistered(final AbstractJingleConnection connection) {
        if (connections.containsValue(connection)) {
            return;
        }
        final IllegalStateException e =
                new IllegalStateException(
                        "JingleConnection has not been registered with connection manager");
        Log.e(Config.LOGTAG, "ensureConnectionIsRegistered() failed. Going to throw", e);
        throw e;
    }

    public void setTerminalSessionState(
            AbstractJingleConnection.Id id, final RtpEndUserState state, final Set<Media> media) {
        this.terminatedSessions.put(
                PersistableSessionId.of(id), new TerminatedRtpSession(state, media));
    }

    void setTerminalSessionState(final RtpSessionProposal proposal, final RtpEndUserState state) {
        this.terminatedSessions.put(
                PersistableSessionId.of(proposal), new TerminatedRtpSession(state, proposal.media));
    }

    public TerminatedRtpSession getTerminalSessionState(final Jid with, final String sessionId) {
        return this.terminatedSessions.getIfPresent(new PersistableSessionId(with, sessionId));
    }

    private void sendSessionProposal(final RtpSessionProposal proposal) {
        final JSONArray media = new JSONArray();
        for (final Media m : proposal.media) {
            media.put(m.toString());
        }
        this.connection.call(
                "Call",
                g -> g.call(proposal.with.toString(), media.toString(), proposal.sessionId),
                result -> {
                    if (!result.ok()) {
                        updateProposedSessionDiscovered(
                                proposal.with, proposal.sessionId, DeviceDiscoveryState.FAILED);
                    }
                });
    }

    private record PersistableSessionId(Jid with, String sessionId) {

        public static PersistableSessionId of(final AbstractJingleConnection.Id id) {
            return new PersistableSessionId(id.with, id.sessionId);
        }

        public static PersistableSessionId of(final RtpSessionProposal proposal) {
            return new PersistableSessionId(proposal.with, proposal.sessionId);
        }
    }

    public record TerminatedRtpSession(RtpEndUserState state, Set<Media> media) {}

    public enum DeviceDiscoveryState {
        SEARCHING,
        SEARCHING_ACKNOWLEDGED,
        DISCOVERED,
        FAILED;

        public RtpEndUserState toEndUserState() {
            return switch (this) {
                case SEARCHING, SEARCHING_ACKNOWLEDGED -> RtpEndUserState.FINDING_DEVICE;
                case DISCOVERED -> RtpEndUserState.RINGING;
                default -> RtpEndUserState.CONNECTIVITY_ERROR;
            };
        }
    }

    public static class RtpSessionProposal implements OngoingRtpSession {
        public final Jid with;
        public final String sessionId;
        public final Set<Media> media;
        private final CallIntegration callIntegration;

        private RtpSessionProposal(
                final Jid with,
                final String sessionId,
                final Set<Media> media,
                final CallIntegration callIntegration) {
            this.with = with;
            this.sessionId = sessionId;
            this.media = media;
            this.callIntegration = callIntegration;
        }

        public static RtpSessionProposal of(
                final Jid with, final Set<Media> media, final CallIntegration callIntegration) {
            return new RtpSessionProposal(with, CryptoHelper.random(16), media, callIntegration);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            RtpSessionProposal proposal = (RtpSessionProposal) o;
            return Objects.equal(with, proposal.with)
                    && Objects.equal(sessionId, proposal.sessionId);
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(with, sessionId);
        }

        @Override
        public Jid getWith() {
            return with;
        }

        @Override
        public String getSessionId() {
            return sessionId;
        }

        @Override
        public CallIntegration getCallIntegration() {
            return this.callIntegration;
        }

        @Override
        public Set<Media> getMedia() {
            return this.media;
        }
    }

    public class ProposalStateCallback implements CallIntegration.Callback {

        private final RtpSessionProposal proposal;

        public ProposalStateCallback(final RtpSessionProposal proposal) {
            this.proposal = proposal;
        }

        @Override
        public void onCallIntegrationShowIncomingCallUi() {}

        @Override
        public void onCallIntegrationDisconnect() {
            Log.d(Config.LOGTAG, "a phone call has just been started. retracting proposal");
            retractSessionProposal(this.proposal);
        }

        @Override
        public void onAudioDeviceChanged(
                final CallIntegration.AudioDevice selectedAudioDevice,
                final Set<CallIntegration.AudioDevice> availableAudioDevices) {
            service.notifyJingleRtpConnectionUpdate(selectedAudioDevice, availableAudioDevices);
        }

        @Override
        public void onCallIntegrationReject() {}

        @Override
        public void onCallIntegrationAnswer() {}

        @Override
        public void onCallIntegrationSilence() {}

        @Override
        public void onCallIntegrationMicrophoneEnabled(boolean enabled) {}
    }
}
