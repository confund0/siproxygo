package com.siproxygo.android.xmpp.processor;

import android.util.Log;
import com.google.common.base.Strings;
import com.siproxygo.Config;
import com.siproxygo.entities.Account;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.xmpp.manager.BookmarkManager;
import com.siproxygo.xmpp.manager.JingleManager;
import com.siproxygo.xmpp.manager.MessageDisplayedSynchronizationManager;
import com.siproxygo.xmpp.manager.MultiUserChatManager;
import com.siproxygo.xmpp.manager.NickManager;
import com.siproxygo.xmpp.manager.PresenceManager;
import com.siproxygo.xmpp.manager.RosterManager;

public class BindProcessor extends XmppConnection.Delegate implements Runnable {

    private final XmppConnectionService service;

    public BindProcessor(final XmppConnectionService service, final XmppConnection connection) {
        super(service.getApplicationContext(), connection);
        this.service = service;
    }

    @Override
    public void run() {
        final var account = this.getAccount();
        final boolean loggedInSuccessfully =
                account.setOption(Account.OPTION_LOGGED_IN_SUCCESSFULLY, true);
        if (loggedInSuccessfully) {
            service.databaseBackend.updateAccount(account);
        }

        if (loggedInSuccessfully) {
            final String displayName = account.getDisplayName();
            if (!Strings.isNullOrEmpty(displayName)) {
                Log.d(
                        Config.LOGTAG,
                        account.getJid().asBareJid()
                                + ": display name wasn't empty on first log in. publishing");
                getManager(NickManager.class).publish(displayName);
            }
        }

        getManager(PresenceManager.class).clear();
        getManager(MultiUserChatManager.class).clearInProgress();
        getManager(JingleManager.class).notifyRebound();
        service.getQuickConversationsService().considerSyncBackground(false);

        getManager(BookmarkManager.class).request();

        if (Config.MESSAGE_DISPLAYED_SYNCHRONIZATION) {
            getManager(MessageDisplayedSynchronizationManager.class).fetch();
        }

        service.connectMultiModeConversations(account);
        getManager(RosterManager.class).syncDirtyContacts();
    }
}
