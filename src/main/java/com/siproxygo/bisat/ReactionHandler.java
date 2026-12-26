package com.siproxygo.bisat;

import com.siproxygo.entities.Account;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.entities.MucOptions;
import com.siproxygo.entities.Reaction;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import net.fellbaum.jemoji.EmojiManager;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class ReactionHandler {

    private final XmppConnectionService service;
    private final Account account;

    ReactionHandler(final XmppConnectionService service, final Account account) {
        this.service = service;
        this.account = account;
    }

    void handle(final String json) {
        final JSONObject event;
        final Collection<String> reactions;
        try {
            event = new JSONObject(json);
            reactions = strings(event.getJSONArray("reactions"));
        } catch (final JSONException e) {
            BisatLog.w("glue_event_bad", "kind", "messageReactions", "account", jid());
            return;
        }
        final String target = event.optString("target");
        BisatLog.d(
                "glue_event",
                "kind",
                "messageReactions",
                "account",
                jid(),
                "target",
                target,
                "count",
                reactions.size(),
                "source",
                event.optString("source"));
        final Jid from = EventPipe.jidOrNull(event.optString("from"));
        if (target.isEmpty() || from == null) {
            BisatLog.w("glue_reaction_bad", "account", jid(), "target", target);
            return;
        }
        final boolean sent = event.optBoolean("sent");
        if (event.optString("type").equals("groupchat")) {
            room(event, from, target, reactions, sent);
        } else {
            chat(event, from, target, reactions, sent);
        }
    }

    private void room(
            final JSONObject event,
            final Jid from,
            final String target,
            final Collection<String> reactions,
            final boolean sent) {
        final Conversation room = service.find(account, from.asBareJid());
        if (room == null || room.getMode() != Conversation.MODE_MULTI) {
            BisatLog.d("glue_room_unknown", "kind", "reaction", "account", jid(), "room", from);
            return;
        }
        final String occupantId = event.optString("occupantId");
        if (occupantId.isEmpty()) {
            BisatLog.d("glue_reaction_no_occupant_id", "account", jid(), "target", target);
            return;
        }
        final Message inMemory = room.findMessageWithServerMsgId(target);
        final Message message =
                inMemory != null
                        ? inMemory
                        : service.databaseBackend.getMessageWithServerMsgId(room, target);
        if (message == null) {
            missing(target);
            return;
        }
        final MucOptions.User user = room.getMucOptions().getUser(occupantId);
        message.setReactions(
                Reaction.withOccupantId(
                        message.getReactions(),
                        reactions,
                        !sent,
                        from,
                        user == null ? null : user.getRealJid(),
                        occupantId));
        service.updateMessage(message, false);
    }

    private void chat(
            final JSONObject event,
            final Jid from,
            final String target,
            final Collection<String> reactions,
            final boolean sent) {
        final Jid peer = sent ? EventPipe.jidOrNull(event.optString("to")) : from;
        final Conversation conversation =
                peer == null ? null : service.find(account, peer.asBareJid());
        if (conversation == null) {
            BisatLog.d("glue_reaction_chat_unknown", "account", jid());
            return;
        }
        final Message inMemory = conversation.findMessageWithUuidOrRemoteId(target, null, null);
        final Message message =
                inMemory != null
                        ? inMemory
                        : service.databaseBackend.getMessageWithUuidOrRemoteId(
                                conversation, target);
        if (message == null) {
            missing(target);
            return;
        }
        final Jid reactionFrom = sent ? account.getJid().asBareJid() : from;
        message.setReactions(
                Reaction.withFrom(message.getReactions(), reactions, !sent, reactionFrom));
        service.updateMessage(message, false);
    }

    private void missing(final String target) {
        BisatLog.d("reaction_target_missing", "account", jid(), "target", target);
    }

    private static List<String> strings(final JSONArray array) throws JSONException {
        final List<String> out = new ArrayList<>(array.length());
        for (int i = 0; i < array.length(); i++) {
            final String reaction = array.getString(i);
            if (EmojiManager.isEmoji(reaction)) {
                out.add(reaction);
            }
        }
        return out;
    }

    private String jid() {
        return account.getJid().asBareJid().toString();
    }
}
