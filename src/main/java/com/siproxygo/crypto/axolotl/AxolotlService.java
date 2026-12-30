package com.siproxygo.crypto.axolotl;

import android.util.Log;
import com.google.common.collect.ImmutableSet;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.siproxygo.Config;
import com.siproxygo.R;
import com.siproxygo.bisat.BisatLog;
import com.siproxygo.bisat.OmemoHandler;
import com.siproxygo.bisat.ResultHandler;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Contact;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.whispersystems.libsignal.SignalProtocolAddress;

public class AxolotlService {

    public static final String PEP_PREFIX = "eu.siacs.conversations.axolotl";
    public static final String PEP_DEVICE_LIST = PEP_PREFIX + ".devicelist";
    public static final String PEP_DEVICE_LIST_NOTIFY = PEP_DEVICE_LIST + "+notify";
    public static final String PEP_BUNDLES = PEP_PREFIX + ".bundles";
    public static final String PEP_VERIFICATION = PEP_PREFIX + ".verification";

    public static final String LOGPREFIX = "AxolotlService";

    private final Account account;
    private final XmppConnectionService service;

    public AxolotlService(final Account account, final XmppConnectionService service) {
        this.account = account;
        this.service = service;
    }

    public static String getLogprefix(Account account) {
        return LOGPREFIX + " (" + account.getJid().asBareJid().toString() + "): ";
    }

    private OmemoHandler omemo() {
        return account.getXmppConnection().omemo();
    }

    public String getOwnFingerprint() {
        return omemo().ownFingerprint();
    }

    public int getOwnDeviceId() {
        return omemo().ownDeviceId();
    }

    public OmemoHandler.Device getDevice(final String fingerprint) {
        final var found = omemo().find(fingerprint);
        return found == null ? null : found.getValue();
    }

    public FingerprintStatus getFingerprintTrust(final String fingerprint) {
        final var found = omemo().find(fingerprint);
        return found == null ? null : status(found.getValue());
    }

    public void setFingerprintTrust(final String fingerprint, final FingerprintStatus status) {
        setTrust(fingerprint, word(status.getTrust()));
    }

    public void commitTrusts(final Map<String, Boolean> fingerprints) {
        for (final var entry : fingerprints.entrySet()) {
            setFingerprintTrust(entry.getKey(), FingerprintStatus.createActive(entry.getValue()));
        }
    }

    public boolean isVerified(final Message message) {
        final var now = getFingerprintTrust(message.getFingerprint());
        return now == null ? message.getOmemoTrust() == Message.OMEMO_VERIFIED : now.isVerified();
    }

    private void setTrust(final String fingerprint, final String trust) {
        final var found = omemo().find(fingerprint);
        if (found == null) {
            BisatLog.d("omemo_trust_unknown", "account", account.getJid().asBareJid());
            service.showErrorToastInUi(R.string.error_trustkeys_title);
            service.updateAccountUi();
            return;
        }
        omemo().setTrust(found.getKey(), found.getValue().id(), trust);
    }

    public void fetchDeviceIds(final Jid jid) {
        omemo().fetch(jid);
    }

    public void clearOtherDevices(final Consumer<ResultHandler.Result> onResult) {
        omemo().clearOtherDevices(onResult);
    }

    public boolean hasEmptyDeviceList(final Jid jid) {
        return omemo().devices(jid).isEmpty();
    }

    public Collection<XmppAxolotlSession> findSessionsForContact(final Contact contact) {
        return sessions(contact.getAddress().asBareJid(), -1);
    }

    public Collection<XmppAxolotlSession> findOwnSessions() {
        return sessions(account.getJid().asBareJid(), getOwnDeviceId());
    }

    public Set<String> getFingerprintsWithTrust(final FingerprintStatus status, final Jid jid) {
        final Jid bare = jid.asBareJid();
        final int skip = bare.equals(account.getJid().asBareJid()) ? getOwnDeviceId() : -1;
        final Set<String> fingerprints = new HashSet<>();
        for (final XmppAxolotlSession session : sessions(bare, skip)) {
            if (status.equals(session.getTrust())) {
                fingerprints.add(session.getFingerprint());
            }
        }
        return fingerprints;
    }

    public boolean hasUndecided(final Collection<Jid> jids) {
        if (hasUndecidedKey(jids) || hasUnfetchedKey(account.getJid())) {
            return true;
        }
        for (final Jid jid : jids) {
            if (hasUnfetchedKey(jid)) {
                return true;
            }
        }
        return false;
    }

    public boolean hasUndecidedKey(final Collection<Jid> jids) {
        final var undecided = FingerprintStatus.createActiveUndecided();
        if (!getFingerprintsWithTrust(undecided, account.getJid()).isEmpty()) {
            return true;
        }
        for (final Jid jid : jids) {
            if (!getFingerprintsWithTrust(undecided, jid).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    public void fetchBeforeSend(final Collection<Jid> jids, final Consumer<Boolean> onEnd) {
        final Set<Jid> all = new LinkedHashSet<>();
        all.add(account.getJid().asBareJid());
        for (final Jid jid : jids) {
            all.add(jid.asBareJid());
        }
        final var left = new AtomicInteger(all.size());
        for (final Jid jid : all) {
            omemo().fetch(
                    jid,
                    () -> {
                        if (left.decrementAndGet() == 0) {
                            onEnd.accept(
                                    all.stream().anyMatch(omemo()::failed) || hasUndecided(jids));
                        }
                    });
        }
    }

    private boolean hasUnfetchedKey(final Jid jid) {
        final Jid bare = jid.asBareJid();
        final int skip = bare.equals(account.getJid().asBareJid()) ? getOwnDeviceId() : -1;
        if (!omemo().unfetched(bare)) {
            return false;
        }
        return !omemo().known(bare)
                || omemo().devices(bare).values().stream()
                        .anyMatch(d -> d.id() != skip && d.active() && d.fingerprint() == null);
    }

    public long getNumTrustedKeys(final Jid jid) {
        return sessions(jid.asBareJid(), -1).stream()
                .filter(s -> s.getTrust().isTrustedAndActive())
                .count();
    }

    public boolean anyTargetHasNoTrustedKeys(final Collection<Jid> jids) {
        for (final Jid jid : jids) {
            if (getNumTrustedKeys(jid) == 0) {
                return true;
            }
        }
        return false;
    }

    public boolean hasPendingKeyFetches(final Collection<Jid> jids) {
        if (omemo().fetching(account.getJid())) {
            return true;
        }
        for (final Jid jid : jids) {
            if (omemo().fetching(jid)) {
                return true;
            }
        }
        return false;
    }

    public boolean hasErrorFetchingDeviceList(final Collection<Jid> jids) {
        for (final Jid jid : jids) {
            if (omemo().failed(jid)) {
                return true;
            }
        }
        return false;
    }

    private List<XmppAxolotlSession> sessions(final Jid jid, final int skip) {
        final List<XmppAxolotlSession> sessions = new ArrayList<>();
        for (final OmemoHandler.Device device : omemo().devices(jid).values()) {
            if (device.id() != skip && device.fingerprint() != null) {
                sessions.add(
                        new XmppAxolotlSession(
                                account,
                                new SignalProtocolAddress(jid.toString(), device.id()),
                                device.fingerprint(),
                                status(device)));
            }
        }
        Collections.sort(sessions);
        return sessions;
    }

    public ImmutableSet<Jid> getCryptoTargets(final Conversation conversation) {
        if (conversation.getMode() == Conversation.MODE_SINGLE) {
            return ImmutableSet.of(conversation.getAddress().asBareJid());
        } else {
            return conversation.getMucOptions().getMembers();
        }
    }

    static FingerprintStatus status(final OmemoHandler.Device device) {
        final FingerprintStatus.Trust trust =
                switch (device.trust()) {
                    case "undecided" -> FingerprintStatus.Trust.UNDECIDED;
                    case "trusted" -> FingerprintStatus.Trust.TRUSTED;
                    case "verified" -> FingerprintStatus.Trust.VERIFIED;
                    default -> FingerprintStatus.Trust.UNTRUSTED;
                };
        return FingerprintStatus.of(trust, device.active());
    }

    static String word(final FingerprintStatus.Trust trust) {
        return switch (trust) {
            case UNDECIDED -> "undecided";
            case TRUSTED -> "trusted";
            case VERIFIED, VERIFIED_X509 -> "verified";
            case UNTRUSTED, COMPROMISED -> "untrusted";
        };
    }


    public void clearErrorsInFetchStatusMap(final Jid jid) {}

    public boolean isPepBroken() {
        return false;
    }

    public void resetBrokenness() {}

    public void regenerateKeys(final boolean wipeOther) {
        Log.d(Config.LOGTAG, "bisat: unported AxolotlService.regenerateKeys");
    }

    public void deleteOmemoIdentity() {
        Log.d(Config.LOGTAG, "bisat: unported AxolotlService.deleteOmemoIdentity");
    }


    public ListenableFuture<XmppAxolotlMessage> prepareKeyTransportMessage(
            final Conversation conversation) {
        return Futures.immediateFailedFuture(new CryptoFailedException("bisat: no Jingle OMEMO"));
    }

    public XmppAxolotlMessage.XmppAxolotlKeyTransportMessage processReceivingKeyTransportMessage(
            final XmppAxolotlMessage message, final boolean postponePreKeyMessageHandling) {
        throw new IllegalStateException("bisat: no Jingle OMEMO");
    }

    public enum FetchStatus {
        PENDING,
        SUCCESS,
        SUCCESS_VERIFIED,
        TIMEOUT,
        SUCCESS_TRUSTED,
        ERROR
    }

    public static class NotVerifiedException extends SecurityException {

        public NotVerifiedException(String message) {
            super(message);
        }
    }
}
