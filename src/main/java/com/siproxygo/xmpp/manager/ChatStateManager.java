package com.siproxygo.xmpp.manager;

import com.google.common.collect.ImmutableBiMap;
import com.siproxygo.Config;
import com.siproxygo.entities.Conversation;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.android.xmpp.model.state.Active;
import com.siproxygo.android.xmpp.model.state.ChatStateNotification;
import com.siproxygo.android.xmpp.model.state.Composing;
import com.siproxygo.android.xmpp.model.state.Gone;
import com.siproxygo.android.xmpp.model.state.Inactive;
import com.siproxygo.android.xmpp.model.state.Paused;
import java.util.HashMap;
import java.util.Objects;

public class ChatStateManager extends AbstractManager {

    private static final ImmutableBiMap<String, Class<? extends ChatStateNotification>> STATES =
            ImmutableBiMap.of(
                    "active", Active.class,
                    "composing", Composing.class,
                    "gone", Gone.class,
                    "inactive", Inactive.class,
                    "paused", Paused.class);

    private final XmppConnectionService service;
    private final HashMap<Jid, Class<? extends ChatStateNotification>> incoming = new HashMap<>();
    private final HashMap<Jid, Class<? extends ChatStateNotification>> outgoing = new HashMap<>();

    public ChatStateManager(final XmppConnectionService service, final XmppConnection connection) {
        super(service.getApplicationContext(), connection);
        this.service = service;
    }

    public void processIncoming(
            final Jid from, final Jid to, final String state, final boolean sent) {
        final Class<? extends ChatStateNotification> chatState = STATES.get(state);
        if (chatState == null) {
            return;
        }
        if (sent) {
            if (to == null) {
                return;
            }
            synchronized (this.outgoing) {
                this.outgoing.put(to.asBareJid(), chatState);
            }
            final var conversation = this.service.find(getAccount(), to);
            final var activity = chatState == Active.class || chatState == Composing.class;
            if (activity) {
                getManager(ActivityManager.class)
                        .record(from, ActivityManager.ActivityType.CHAT_STATE);
            }
            if (conversation == null || conversation.getContact().isSelf()) {
                return;
            }
            if (activity) {
                this.service.markRead(conversation);
            }
            return;
        }
        if (from.asBareJid().equals(getAccount().getJid().asBareJid())) {
            return;
        }
        final Class<? extends ChatStateNotification> previous;
        synchronized (this.incoming) {
            previous = this.incoming.put(from.asBareJid(), chatState);
        }
        if (!Objects.equals(previous, chatState)) {
            this.service.updateConversationUi();
        }
    }

    public void resetChatStates() {
        synchronized (this.incoming) {
            this.incoming.clear();
        }
    }

    public void sendChatState(
            final Conversation conversation,
            final Class<? extends ChatStateNotification> chatState) {
        if (this.setOutgoingChatState(conversation, chatState)) {
            this.sendChatState(conversation);
        }
    }

    private void sendChatState(final Conversation conversation) {
        if (!conversation.getAccount().isChatStatesOn()) {
            return;
        }
        final var address = conversation.getAddress().asBareJid();
        final Class<? extends ChatStateNotification> chatState;
        synchronized (this.outgoing) {
            chatState = this.outgoing.get(address);
        }
        final var state =
                STATES.inverse().get(chatState == null ? Config.DEFAULT_CHAT_STATE : chatState);
        this.connection.call(
                "SendChatState", glue -> glue.sendChatState(address.toString(), state), null);
    }

    public boolean setOutgoingChatState(
            final Conversation conversation,
            final Class<? extends ChatStateNotification> chatState) {
        if (conversation.getMode() == Conversation.MODE_SINGLE
                        && !conversation.getContact().isSelf()
                || (conversation.isPrivateAndNonAnonymous()
                        && conversation.getNextCounterpart() == null)) {
            synchronized (this.outgoing) {
                final var previous =
                        this.outgoing.put(conversation.getAddress().asBareJid(), chatState);
                final var normalized = previous == null ? Active.class : previous;
                return !Objects.equals(normalized, chatState);
            }
        }
        return false;
    }

    public Class<? extends ChatStateNotification> getIncoming(final Jid address) {
        synchronized (this.incoming) {
            return this.incoming.get(address.asBareJid());
        }
    }

    public static void send(
            final Conversation conversation, final Class<? extends ChatStateNotification> state) {
        final var account = conversation.getAccount();
        final var manager = account.getXmppConnection().getManager(ChatStateManager.class);
        manager.sendChatState(conversation, state);
    }
}
