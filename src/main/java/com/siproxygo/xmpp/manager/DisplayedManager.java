package com.siproxygo.xmpp.manager;

import com.google.common.collect.Collections2;
import com.google.common.collect.Iterables;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Conversational;
import com.siproxygo.entities.Message;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.XmppConnection;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

public class DisplayedManager extends AbstractManager {

    public DisplayedManager(final XmppConnectionService service, final XmppConnection connection) {
        super(service.getApplicationContext(), connection);
    }

    public void displayed(final List<Message> readMessages) {
        final var last =
                Iterables.getLast(
                        Collections2.filter(
                                readMessages,
                                m ->
                                        !m.isPrivateMessage()
                                                && m.getStatus() == Message.STATUS_RECEIVED),
                        null);
        if (last == null) {
            return;
        }

        final Conversation conversation;
        if (last.getConversation() instanceof Conversation c) {
            conversation = c;
        } else {
            return;
        }

        final boolean isPrivateAndNonAnonymousMuc =
                conversation.getMode() == Conversation.MODE_MULTI
                        && conversation.isPrivateAndNonAnonymous();

        final boolean sendDisplayedMarker =
                conversation.getAccount().isReceiptsOn()
                        && (last.trusted() || isPrivateAndNonAnonymousMuc)
                        && ((last.getConversation().getMode() == Conversation.MODE_SINGLE
                                        && last.getRemoteMsgId() != null)
                                || (last.getConversation().getMode() == Conversational.MODE_MULTI
                                        && last.getServerMsgId() != null))
                        && (last.markable || isPrivateAndNonAnonymousMuc);

        getManager(MessageDisplayedSynchronizationManager.class).displayed(last);
        if (sendDisplayedMarker) {
            final String json = messageJson(last);
            this.connection.call("SendDisplayed", glue -> glue.sendDisplayed(json), null);
        }
    }

    static String messageJson(final Message message) {
        final boolean room = message.getConversation().getMode() == Conversational.MODE_MULTI;
        final String roomSource;
        if (message.isPrivateMessage()) {
            roomSource = "private";
        } else if (room) {
            roomSource = "groupchat";
        } else {
            roomSource = "";
        }
        try {
            return new JSONObject()
                    .put("id", message.getRemoteMsgId())
                    .put("from", String.valueOf(message.getCounterpart()))
                    .put("to", message.getConversation().getAccount().getJid().toString())
                    .put("type", roomSource.equals("groupchat") ? "groupchat" : "chat")
                    .put("sent", false)
                    .put("stanzaId", message.getServerMsgId())
                    .put("markable", message.markable)
                    .put("roomSource", roomSource)
                    .toString();
        } catch (final JSONException e) {
            throw new AssertionError(e);
        }
    }
}
