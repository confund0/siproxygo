package com.siproxygo.ui;

import androidx.annotation.Nullable;
import com.google.common.base.Strings;
import com.siproxygo.entities.Account;
import com.siproxygo.xmpp.Jid;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

public final class AccountDraft {

    public enum Key {
        JID(AccountActivity.BASIC_TAB),
        PASSWORD(AccountActivity.BASIC_TAB),
        NICKNAME(AccountActivity.BASIC_TAB),
        ENABLED(AccountActivity.BASIC_TAB),
        HOST(AccountActivity.CONNECTION_TAB),
        PORT(AccountActivity.CONNECTION_TAB),
        PROXY_TYPE(AccountActivity.CONNECTION_TAB),
        PROXY_HOST(AccountActivity.CONNECTION_TAB),
        PROXY_PORT(AccountActivity.CONNECTION_TAB),
        PROXY_USER(AccountActivity.CONNECTION_TAB),
        PROXY_PASSWORD(AccountActivity.CONNECTION_TAB),
        BTBV(AccountActivity.SECURITY_TAB),
        CLIENT_CERT(AccountActivity.SECURITY_TAB),
        CALLS(AccountActivity.FEATURES_TAB),
        CORRECTION(AccountActivity.FEATURES_TAB),
        RECEIPTS(AccountActivity.PRIVACY_TAB),
        CHAT_STATES(AccountActivity.PRIVACY_TAB),
        IDLE(AccountActivity.PRIVACY_TAB),
        SHARE_AVAILABILITY(AccountActivity.PRIVACY_TAB);

        final int tab;

        Key(final int tab) {
            this.tab = tab;
        }
    }

    public enum Field {
        NONE,
        JID,
        JID_TAKEN,
        PORT,
        PROXY_HOST,
        PROXY_PORT;

        boolean onBasicTab() {
            return this == JID || this == JID_TAKEN;
        }
    }

    private final Map<Key, Object> saved = new EnumMap<>(Key.class);
    private final Map<Key, Object> values = new EnumMap<>(Key.class);
    private Field error = Field.NONE;
    private final boolean newAccount;

    public AccountDraft(final Account account) {
        this(account, false);
    }

    AccountDraft(final Account account, final boolean newAccount) {
        this.newAccount = newAccount;
        follow(account);
    }

    boolean isNewAccount() {
        return newAccount;
    }

    public void follow(final Account account) {
        final Map<Key, Object> now = new EnumMap<>(Key.class);
        now.put(Key.JID, newAccount ? "" : account.getJid().asBareJid().toString());
        now.put(Key.PASSWORD, "");
        now.put(Key.NICKNAME, Strings.nullToEmpty(account.getDisplayName()));
        now.put(Key.ENABLED, account.isEnabled());
        now.put(Key.HOST, account.getHostname());
        now.put(Key.PORT, portText(account.getPort()));
        now.put(Key.PROXY_TYPE, Strings.nullToEmpty(account.getProxyType()));
        now.put(Key.PROXY_HOST, Strings.nullToEmpty(account.getProxyHost()));
        now.put(Key.PROXY_PORT, portText(account.getProxyPort()));
        now.put(Key.PROXY_USER, Strings.nullToEmpty(account.getProxyUser()));
        now.put(Key.PROXY_PASSWORD, Strings.nullToEmpty(account.getProxyPassword()));
        now.put(Key.BTBV, account.isBtbvOn());
        now.put(Key.CLIENT_CERT, Strings.nullToEmpty(account.getPrivateKeyAlias()));
        now.put(Key.CALLS, account.isCallsOn());
        now.put(Key.CORRECTION, account.isCorrectionOn());
        now.put(Key.RECEIPTS, account.isReceiptsOn());
        now.put(Key.CHAT_STATES, account.isChatStatesOn());
        now.put(Key.IDLE, account.isIdleOn());
        now.put(Key.SHARE_AVAILABILITY, account.isShareAvailabilityOn());
        for (final Key key : Key.values()) {
            if (!isChanged(key)) {
                values.put(key, now.get(key));
            }
            saved.put(key, now.get(key));
        }
    }

    private static String portText(final int port) {
        return port > 0 ? String.valueOf(port) : "";
    }

    private static final String DEFAULT_PORT = "5222";

    private static final String ORBOT_HOST = "127.0.0.1";
    private static final String ORBOT_PORT = "9050";

    public boolean hasHostOverride() {
        return !text(Key.HOST).isEmpty();
    }

    public void clearHostOverride() {
        set(Key.HOST, "");
        set(Key.PORT, DEFAULT_PORT);
    }

    public boolean isOrbotProxy() {
        return "socks5".equals(text(Key.PROXY_TYPE))
                && ORBOT_HOST.equals(text(Key.PROXY_HOST))
                && ORBOT_PORT.equals(text(Key.PROXY_PORT))
                && text(Key.PROXY_USER).isEmpty()
                && text(Key.PROXY_PASSWORD).isEmpty();
    }

    public void setOrbotProxy(final boolean useOrbot) {
        if (useOrbot) {
            set(Key.PROXY_TYPE, "socks5");
            set(Key.PROXY_HOST, ORBOT_HOST);
            set(Key.PROXY_PORT, ORBOT_PORT);
            set(Key.PROXY_USER, "");
            set(Key.PROXY_PASSWORD, "");
        } else {
            set(Key.PROXY_TYPE, "");
        }
    }

    public void set(final Key key, final Object value) {
        values.put(key, value);
    }

    public String text(final Key key) {
        return (String) values.get(key);
    }

    public boolean flag(final Key key) {
        return (Boolean) values.get(key);
    }

    private boolean isChanged(final Key key) {
        return !Objects.equals(values.get(key), saved.get(key));
    }

    public boolean isChanged(final int tab) {
        for (final Key key : Key.values()) {
            if (key.tab == tab && isChanged(key)) {
                return true;
            }
        }
        return false;
    }

    public boolean isChanged() {
        for (final Key key : Key.values()) {
            if (isChanged(key)) {
                return true;
            }
        }
        return false;
    }

    public boolean isNicknameChanged() {
        return isChanged(Key.NICKNAME);
    }

    public boolean onlyNicknameChanged() {
        if (!isChanged(Key.NICKNAME)) {
            return false;
        }
        for (final Key key : Key.values()) {
            if (key != Key.NICKNAME && isChanged(key)) {
                return false;
            }
        }
        return true;
    }

    public void undo(final int tab) {
        for (final Key key : Key.values()) {
            if (key.tab == tab) {
                values.put(key, saved.get(key));
            }
        }
        final int errorTab =
                error.onBasicTab() ? AccountActivity.BASIC_TAB : AccountActivity.CONNECTION_TAB;
        if (tab == errorTab) {
            error = Field.NONE;
        }
    }

    public Field error() {
        return error;
    }

    Jid pendingJid() {
        return isChanged(Key.JID) ? parseJid(text(Key.JID)) : null;
    }

    void markJidTaken() {
        error = Field.JID_TAKEN;
    }

    @Nullable
    private static Jid parseJid(final String text) {
        try {
            final Jid jid = Jid.ofUserInput(text);
            return jid.getLocal() == null ? null : jid.asBareJid();
        } catch (final IllegalArgumentException e) {
            return null;
        }
    }

    public Field applyTo(final Account account) {
        error = isChanged(AccountActivity.CONNECTION_TAB) ? validate() : Field.NONE;
        final Jid jid = pendingJid();
        if (error == Field.NONE && (newAccount || isChanged(Key.JID)) && jid == null) {
            error = Field.JID;
        }
        if (error != Field.NONE) {
            return error;
        }
        if (jid != null) {
            account.setJid(jid);
        }
        if (isChanged(Key.PASSWORD)) {
            account.setPassword(text(Key.PASSWORD));
        }
        if (isChanged(Key.NICKNAME)) {
            final String nickname = text(Key.NICKNAME);
            account.setDisplayName(nickname.isEmpty() ? null : nickname);
        }
        if (isChanged(Key.ENABLED)) {
            setEnabled(account, flag(Key.ENABLED));
        }
        if (isChanged(Key.HOST)) {
            account.setHostname(text(Key.HOST));
        }
        if (isChanged(Key.PORT)) {
            final Integer port = parsePort(text(Key.PORT));
            account.setPort(port == null ? 0 : port);
        }
        final boolean noProxy = text(Key.PROXY_TYPE).isEmpty();
        final boolean typeChanged = isChanged(Key.PROXY_TYPE);
        if (typeChanged) {
            account.setProxyType(text(Key.PROXY_TYPE));
        }
        if (typeChanged || isChanged(Key.PROXY_HOST)) {
            account.setProxyHost(noProxy ? "" : text(Key.PROXY_HOST));
        }
        if (typeChanged || isChanged(Key.PROXY_PORT)) {
            final Integer proxyPort = parsePort(text(Key.PROXY_PORT));
            account.setProxyPort(noProxy || proxyPort == null ? 0 : proxyPort);
        }
        if (typeChanged || isChanged(Key.PROXY_USER)) {
            account.setProxyUser(noProxy ? "" : text(Key.PROXY_USER));
        }
        if (typeChanged || isChanged(Key.PROXY_PASSWORD)) {
            account.setProxyPassword(noProxy ? "" : text(Key.PROXY_PASSWORD));
        }
        if (isChanged(Key.BTBV)) {
            account.setBtbv(flag(Key.BTBV));
        }
        if (isChanged(Key.CLIENT_CERT)) {
            final String alias = text(Key.CLIENT_CERT);
            account.setPrivateKeyAlias(alias.isEmpty() ? null : alias);
        }
        if (isChanged(Key.CALLS)) {
            account.setCalls(flag(Key.CALLS));
        }
        if (isChanged(Key.CORRECTION)) {
            account.setCorrection(flag(Key.CORRECTION));
        }
        if (isChanged(Key.RECEIPTS)) {
            account.setReceipts(flag(Key.RECEIPTS));
        }
        if (isChanged(Key.CHAT_STATES)) {
            account.setChatStates(flag(Key.CHAT_STATES));
        }
        if (isChanged(Key.IDLE)) {
            account.setIdle(flag(Key.IDLE));
        }
        if (isChanged(Key.SHARE_AVAILABILITY)) {
            account.setShareAvailability(flag(Key.SHARE_AVAILABILITY));
        }
        return Field.NONE;
    }

    static void setEnabled(final Account account, final boolean enabled) {
        if (enabled) {
            account.setOption(Account.OPTION_SOFT_DISABLED, false);
        }
        account.setOption(Account.OPTION_DISABLED, !enabled);
    }

    private Field validate() {
        final String portText = text(Key.PORT);
        if (!portText.isEmpty() && parsePort(portText) == null) {
            return Field.PORT;
        }
        if (!text(Key.PROXY_TYPE).isEmpty()) {
            if (text(Key.PROXY_HOST).isEmpty()) {
                return Field.PROXY_HOST;
            }
            if (parsePort(text(Key.PROXY_PORT)) == null) {
                return Field.PROXY_PORT;
            }
        }
        return Field.NONE;
    }

    @Nullable
    private static Integer parsePort(final String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        try {
            final int port = Integer.parseInt(text.trim());
            return port >= 1 && port <= 65535 ? port : null;
        } catch (final NumberFormatException e) {
            return null;
        }
    }
}
