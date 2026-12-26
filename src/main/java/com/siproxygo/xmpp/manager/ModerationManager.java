package com.siproxygo.xmpp.manager;

import android.util.Log;
import com.google.common.collect.Collections2;
import com.google.common.collect.ImmutableSet;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;
import com.google.common.util.concurrent.SettableFuture;
import com.siproxygo.Config;
import com.siproxygo.entities.Message;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.XmppConnection;

public class ModerationManager extends AbstractManager {

    public ModerationManager(final XmppConnectionService service, final XmppConnection connection) {
        super(service.getApplicationContext(), connection);
    }

    public ListenableFuture<Void> moderate(final Message message) {
        final var serverMsgId = message.getServerMsgId();
        final var previous = message.getEditedServerMessageIds();
        if (!previous.isEmpty()) {
            Log.d(
                    Config.LOGTAG,
                    getAccount().getJid()
                            + ": requesting deletion of previous stanza-ids: "
                            + previous);
        }
        final var serverMsgIds =
                new ImmutableSet.Builder<String>().add(serverMsgId).addAll(previous).build();
        final var room = message.getConversation().getAddress().asBareJid().toString();
        final var futures =
                Collections2.transform(
                        serverMsgIds,
                        id -> {
                            final SettableFuture<Void> done = SettableFuture.create();
                            connection.call(
                                    "ModerateMessage",
                                    glue -> glue.moderateMessage(room, id, ""),
                                    result -> {
                                        if (result.ok()) {
                                            done.set(null);
                                        } else {
                                            done.setException(
                                                    new IllegalStateException(
                                                            result.error().shortText()));
                                        }
                                    });
                            return done;
                        });
        return Futures.transform(
                Futures.allAsList(futures), results -> null, MoreExecutors.directExecutor());
    }
}
