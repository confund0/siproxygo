package com.siproxygo.crypto.axolotl;

import com.siproxygo.entities.Account;
import org.whispersystems.libsignal.SignalProtocolAddress;

public class XmppAxolotlSession implements Comparable<XmppAxolotlSession> {

    private final Account account;
    private final SignalProtocolAddress remoteAddress;
    private final String fingerprint;
    private final FingerprintStatus trust;

    public XmppAxolotlSession(
            final Account account,
            final SignalProtocolAddress remoteAddress,
            final String fingerprint,
            final FingerprintStatus trust) {
        this.account = account;
        this.remoteAddress = remoteAddress;
        this.fingerprint = fingerprint;
        this.trust = trust;
    }

    public String getFingerprint() {
        return fingerprint;
    }

    public SignalProtocolAddress getRemoteAddress() {
        return remoteAddress;
    }

    public FingerprintStatus getTrust() {
        return trust;
    }

    public Account getAccount() {
        return account;
    }

    @Override
    public int compareTo(final XmppAxolotlSession o) {
        return getTrust().compareTo(o.getTrust());
    }
}
