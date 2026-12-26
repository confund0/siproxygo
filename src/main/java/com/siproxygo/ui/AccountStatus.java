package com.siproxygo.ui;

import android.content.Context;
import com.google.common.base.Strings;
import com.siproxygo.AppSettings;
import com.siproxygo.R;
import com.siproxygo.entities.Account;
import com.siproxygo.utils.TorServiceUtils;
import com.siproxygo.android.xmpp.model.stanza.Presence;

public final class AccountStatus {

    public enum Action {
        NONE,
        CONNECT,
        ENABLE,
        GRANT_PERMISSION,
        INSTALL_ORBOT,
        START_ORBOT,
        ACCEPT,
        TRUST_CERT
    }

    public final int textResId;
    public final Action action;

    private AccountStatus(final int textResId, final Action action) {
        this.textResId = textResId;
        this.action = action;
    }

    public static AccountStatus of(final Context context, final Account account) {
        if (account == null) {
            return new AccountStatus(R.string.connect, Action.NONE);
        }
        final Account.State status = account.getStatus();
        if (status == Account.State.CONNECTING || status == Account.State.REGISTRATION_SUCCESSFUL) {
            return new AccountStatus(R.string.account_status_connecting, Action.NONE);
        }
        if (status == Account.State.DISABLED) {
            return new AccountStatus(R.string.enable, Action.ENABLE);
        }
        if (status == Account.State.MISSING_LOCAL_NETWORK_PERMISSION) {
            return new AccountStatus(R.string.grant_permission, Action.GRANT_PERMISSION);
        }
        if (torNeedsInstall(context, account)) {
            return new AccountStatus(R.string.install_orbot, Action.INSTALL_ORBOT);
        }
        if (torNeedsStart(account)) {
            return new AccountStatus(R.string.start_orbot, Action.START_ORBOT);
        }
        if (status == Account.State.PENDING_OAUTH_AUTHORIZATION) {
            return new AccountStatus(R.string.next, Action.NONE);
        }
        if (account.isOnlineAndConnected()) {
            return new AccountStatus(R.string.account_status_connected, Action.NONE);
        }
        if (account.getLastErrorStatus() == Account.State.DOWNGRADE_ATTACK
                && account.getPinnedMechanismPriority() >= 0) {
            return new AccountStatus(R.string.accept, Action.ACCEPT);
        }
        if (status == Account.State.TLS_ERROR
                && !Strings.isNullOrEmpty(account.getOfferedSpki())) {
            return new AccountStatus(R.string.trust_this_certificate, Action.TRUST_CERT);
        }
        return new AccountStatus(R.string.connect, Action.CONNECT);
    }

    private static boolean torNeedsInstall(final Context context, final Account account) {
        return account.getStatus() == Account.State.PROXY_NOT_AVAILABLE
                && AppSettings.isOrbotProxyUrl(account.proxyUrl())
                && !TorServiceUtils.isOrbotInstalled(context);
    }

    private static boolean torNeedsStart(final Account account) {
        return account.getStatus() == Account.State.PROXY_NOT_AVAILABLE
                && AppSettings.isOrbotProxyUrl(account.proxyUrl());
    }

    public static int presenceColorRes(final Presence.Availability status) {
        return switch (status) {
            case CHAT, ONLINE -> R.color.green_500;
            case AWAY, XA -> R.color.orange_500;
            case DND -> R.color.red_500;
            default -> 0;
        };
    }
}
