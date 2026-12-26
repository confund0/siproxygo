package com.siproxygo.services;

import android.content.Context;
import com.siproxygo.Conversations;

public abstract class AbstractQuickConversationsService {

    protected final XmppConnectionService service;

    public AbstractQuickConversationsService(XmppConnectionService service) {
        this.service = service;
    }

    public abstract void considerSync();

    public static boolean isContactListIntegration(final Context context) {
        return Conversations.getInstance(context).isDeclaredContactsPermissions();
    }

    public abstract void signalAccountStateChange();

    public abstract boolean isSynchronizing();

    public abstract void considerSyncBackground(boolean force);
}
