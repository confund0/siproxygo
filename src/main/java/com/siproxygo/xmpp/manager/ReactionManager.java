package com.siproxygo.xmpp.manager;

import android.util.Log;
import com.google.common.base.Strings;
import com.google.common.collect.Collections2;
import com.google.common.collect.ImmutableSet;
import com.google.gson.JsonArray;
import com.siproxygo.Config;
import com.siproxygo.bisat.BisatLog;
import com.siproxygo.bisat.ResultHandler;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Conversational;
import com.siproxygo.entities.Message;
import com.siproxygo.entities.Reaction;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.utils.Emoticons;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import java.util.Collection;
import java.util.function.Consumer;

public class ReactionManager extends AbstractManager {

    private final XmppConnectionService service;

    public ReactionManager(final XmppConnectionService service, final XmppConnection connection) {
        super(service.getApplicationContext(), connection);
        this.service = service;
    }

    public boolean sendReactions(final Message message, final Collection<String> reactions) {
        final Conversation conversation;
        if (message.getConversation() instanceof Conversation c) {
            conversation = c;
        } else {
            return false;
        }
        final var isPrivateMessage = message.isPrivateMessage();
        final Jid reactTo;
        final boolean room;
        final String reactToId;
        final Collection<Reaction> combinedReactions;
        if (conversation.getMode() == Conversational.MODE_MULTI && !isPrivateMessage) {
            final var mucOptions = conversation.getMucOptions();
            if (!mucOptions.participating()) {
                Log.e(Config.LOGTAG, "not participating in MUC");
                return false;
            }
            final var self = mucOptions.getSelf();
            final String occupantId = self.getOccupantId();
            if (Strings.isNullOrEmpty(occupantId)) {
                Log.e(Config.LOGTAG, "occupant id not found for reaction in MUC");
                return false;
            }
            final var existingRaw =
                    ImmutableSet.copyOf(
                            Collections2.transform(message.getReactions(), r -> r.reaction));
            final var reactionsAsExistingVariants =
                    ImmutableSet.copyOf(
                            Collections2.transform(
                                    reactions, r -> Emoticons.existingVariant(r, existingRaw)));
            if (!reactions.equals(reactionsAsExistingVariants)) {
                Log.d(Config.LOGTAG, "modified reactions to existing variants");
            }
            reactToId = message.getServerMsgId();
            reactTo = conversation.getAddress().asBareJid();
            room = true;
            combinedReactions =
                    Reaction.withOccupantId(
                            message.getReactions(),
                            reactionsAsExistingVariants,
                            false,
                            self.getFullJid(),
                            conversation.getAccount().getJid(),
                            occupantId);
        } else {
            reactToId = message.getMessageId();
            room = false;
            if (isPrivateMessage) {
                reactTo = message.getCounterpart();
            } else {
                reactTo = conversation.getAddress().asBareJid();
            }
            combinedReactions =
                    Reaction.withFrom(
                            message.getReactions(),
                            reactions,
                            false,
                            conversation.getAccount().getJid());
        }
        if (reactTo == null || Strings.isNullOrEmpty(reactToId)) {
            Log.e(Config.LOGTAG, "could not find id to react to");
            return false;
        }
        final String to = reactTo.toString();
        final var array = new JsonArray();
        reactions.forEach(array::add);
        final String reactionsJSON = array.toString();
        final Collection<Reaction> previous = message.getReactions();
        final Consumer<ResultHandler.Result> onResult =
                result -> {
                    if (!result.ok()) {
                        message.setReactions(previous);
                        this.getDatabase().updateMessage(message, false);
                        this.service.updateConversationUi();
                        BisatLog.w(
                                "reaction_send_failed",
                                "account",
                                getAccount().getJid().asBareJid(),
                                "op",
                                result.op(),
                                "target",
                                reactToId,
                                "code",
                                result.error().code());
                    }
                };
        if (room) {
            connection.call(
                    "ReactInRoom", glue -> glue.reactInRoom(to, reactToId, reactionsJSON), onResult);
        } else {
            connection.call("React", glue -> glue.react(to, reactToId, reactionsJSON), onResult);
        }
        message.setReactions(combinedReactions);
        this.getDatabase().updateMessage(message, false);
        this.service.updateConversationUi();
        return true;
    }
}
