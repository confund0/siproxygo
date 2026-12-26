package com.siproxygo.xmpp.manager;

import android.util.Log;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.common.collect.ImmutableSet;
import com.siproxygo.Config;
import com.siproxygo.entities.Blockable;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.OnUpdateBlocklist;
import com.siproxygo.xmpp.XmppConnection;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import org.json.JSONArray;

public class BlockingManager extends AbstractManager {

    private final XmppConnectionService service;

    private final HashSet<Jid> blocklist = new HashSet<>();

    public BlockingManager(final XmppConnectionService service, final XmppConnection connection) {
        super(service, connection);
        this.service = service;
    }

    public void setBlocklist(final Collection<Jid> addresses) {
        synchronized (this.blocklist) {
            this.blocklist.clear();
            this.blocklist.addAll(addresses);
        }
        removeBlockedConversations(addresses);
        service.updateBlocklistUi(OnUpdateBlocklist.Status.BLOCKED);
    }

    public void pushBlock(final Collection<Jid> addresses) {
        synchronized (this.blocklist) {
            this.blocklist.addAll(addresses);
        }
        this.removeBlockedConversations(addresses);
        this.service.updateBlocklistUi(OnUpdateBlocklist.Status.BLOCKED);
    }

    public void pushUnblock(final Collection<Jid> addresses, final boolean all) {
        synchronized (this.blocklist) {
            if (all) {
                this.blocklist.clear();
            } else {
                this.blocklist.removeAll(addresses);
            }
        }
        this.service.updateBlocklistUi(OnUpdateBlocklist.Status.UNBLOCKED);
    }

    private void removeBlockedConversations(final Collection<Jid> addresses) {
        var removed = false;
        for (final Jid address : addresses) {
            removed |= service.removeBlockedConversations(getAccount(), address);
        }
        if (removed) {
            service.updateConversationUi();
        }
    }

    public ImmutableSet<Jid> getBlocklist() {
        synchronized (this.blocklist) {
            return ImmutableSet.copyOf(this.blocklist);
        }
    }

    public boolean isBlocked(final Jid address) {
        synchronized (this.blocklist) {
            return this.blocklist.contains(address)
                    || this.blocklist.contains(address.asBareJid())
                    || this.blocklist.contains(address.getDomain());
        }
    }

    public boolean hasFeature() {
        return true;
    }

    public boolean hasSpamReporting() {
        return false;
    }

    public boolean block(
            @NonNull final Blockable blockable,
            final boolean reportSpam,
            @Nullable final String serverMsgId) {
        final var address = blockable.getBlockedAddress();
        final var jids = new JSONArray(List.of(address.toString())).toString();
        connection.call(
                "Block",
                glue -> glue.block(jids),
                result -> {
                    if (result.ok()) {
                        synchronized (blocklist) {
                            blocklist.add(address);
                        }
                        service.updateBlocklistUi(OnUpdateBlocklist.Status.BLOCKED);
                    } else {
                        Log.d(
                                Config.LOGTAG,
                                getAccount().getJid().asBareJid()
                                        + ": could not block "
                                        + address
                                        + " "
                                        + result.error());
                    }
                });
        if (address.isFullJid()) {
            return false;
        } else if (service.removeBlockedConversations(getAccount(), address)) {
            service.updateConversationUi();
            return true;
        } else {
            return false;
        }
    }

    public void unblock(@NonNull final Blockable blockable) {
        final var address = blockable.getBlockedAddress();
        final var jids = new JSONArray(List.of(address.toString())).toString();
        connection.call(
                "Unblock",
                glue -> glue.unblock(jids),
                result -> {
                    if (result.ok()) {
                        synchronized (blocklist) {
                            blocklist.remove(address);
                        }
                        service.updateBlocklistUi(OnUpdateBlocklist.Status.UNBLOCKED);
                    } else {
                        Log.d(
                                Config.LOGTAG,
                                getAccount().getJid().asBareJid()
                                        + ": could not unblock "
                                        + address
                                        + " "
                                        + result.error());
                    }
                });
    }
}
