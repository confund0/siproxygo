package com.siproxygo.android.xmpp.processor;

import static com.siproxygo.utils.Random.SECURE_RANDOM;

import android.util.Log;
import com.siproxygo.Config;
import com.siproxygo.entities.Account;
import com.siproxygo.http.ServiceOutageStatus;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.xmpp.manager.ClientStateIndicationManager;
import com.siproxygo.xmpp.manager.JingleManager;
import com.siproxygo.xmpp.manager.MultiUserChatManager;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

public class AccountStateProcessor extends XmppConnection.Delegate
        implements Consumer<Account.State> {

    private final XmppConnectionService service;

    public AccountStateProcessor(final XmppConnectionService service, XmppConnection connection) {
        super(service.getApplicationContext(), connection);
        this.service = service;
    }

    @Override
    public void accept(final Account.State status) {
        final var account = getAccount();
        if (ServiceOutageStatus.isPossibleOutage(status)) {
            this.service.fetchServiceOutageStatus(account);
        }
        this.service.updateAccountUi();

        if (account.getStatus() == Account.State.ONLINE || account.getStatus().isError()) {
            this.service.getQuickConversationsService().signalAccountStateChange();
        }

        if (account.getStatus() == Account.State.ONLINE) {
            if (account.setShowErrorNotification(true)) {
                this.service.databaseBackend.updateAccount(account);
            }
            final var csiManager = getManager(ClientStateIndicationManager.class);
            if (csiManager.hasFeature()) {
                if (this.service.checkListeners()) {
                    csiManager.indicateInactive();
                } else {
                    csiManager.indicateActive();
                }
            }
            final var mucManager = getManager(MultiUserChatManager.class);
            final var conversations = this.service.getConversations();
            for (final var conversation : conversations) {
                final boolean inProgressJoin = mucManager.isJoinInProgress(conversation);
                if (conversation.getAccount() == account && !inProgressJoin) {
                    this.service.sendUnsentMessages(conversation);
                }
            }
            this.service.scheduleWakeUpCall(
                    Config.PING_MAX_INTERVAL * 1000L, account.getUuid().hashCode());
        } else if (account.getStatus() == Account.State.OFFLINE
                || account.getStatus() == Account.State.DISABLED
                || account.getStatus() == Account.State.LOGGED_OUT) {
            final int timeToReconnect = SECURE_RANDOM.nextInt(10) + 2;
            this.service.scheduleWakeUpCall(timeToReconnect, account.getUuid().hashCode());
        } else if (account.getStatus() == Account.State.REGISTRATION_SUCCESSFUL) {
            this.service.databaseBackend.updateAccount(account);
            this.service.reconnectAccount(account);
        } else if (account.getStatus() != Account.State.CONNECTING) {
            if (connection != null && account.getStatus().isAttemptReconnect()) {
                final boolean aggressive =
                        account.getStatus() == Account.State.SEE_OTHER_HOST
                                || getManager(JingleManager.class).hasJingleRtpConnection();
                final int next = connection.getTimeToNextAttempt(aggressive);
                if (next <= 0) {
                    Log.d(
                            Config.LOGTAG,
                            account.getJid().asBareJid()
                                    + ": error connecting account. reconnecting now.");
                    this.service.reconnectAccount(account);
                } else {
                    final int attempt = connection.getAttempt() + 1;
                    Log.d(
                            Config.LOGTAG,
                            account.getJid().asBareJid()
                                    + ": error connecting account. try again in "
                                    + next
                                    + "s for the "
                                    + attempt
                                    + " time. aggressive="
                                    + aggressive);
                    this.service.scheduleWakeUpCall(next, account.getUuid().hashCode());
                    if (aggressive) {
                        this.service.internalPingExecutor.schedule(
                                service::manageAccountConnectionStatesInternal,
                                (next * 1000L) + 50,
                                TimeUnit.MILLISECONDS);
                    }
                }
            }
        }
        this.service.getNotificationService().updateErrorNotification();
    }
}
