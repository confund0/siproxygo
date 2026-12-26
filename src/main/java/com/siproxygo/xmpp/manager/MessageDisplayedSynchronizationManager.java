package com.siproxygo.xmpp.manager;

import android.util.Log;
import com.google.common.base.Strings;
import com.siproxygo.Config;
import com.siproxygo.bisat.BisatLog;
import com.siproxygo.bisat.GoGlue;
import com.siproxygo.bisat.ResultHandler;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import org.json.JSONArray;
import org.json.JSONException;

public class MessageDisplayedSynchronizationManager extends AbstractManager {

    private final XmppConnectionService service;

    public MessageDisplayedSynchronizationManager(
            final XmppConnectionService service, XmppConnection connection) {
        super(service.getApplicationContext(), connection);
        this.service = service;
    }

    public void apply(final String chat, final String stanzaId) {
        if (!Config.MESSAGE_DISPLAYED_SYNCHRONIZATION) {
            Log.d(Config.LOGTAG, "processing MDS is disabled");
            return;
        }
        final var account = getAccount();
        final Jid jid = Jid.Invalid.getNullForInvalid(Jid.ofOrInvalid(chat));
        final Conversation conversation =
                jid == null || Strings.isNullOrEmpty(stanzaId) ? null : service.find(account, jid);
        BisatLog.d(
                "mds_apply",
                "account",
                account.getJid().asBareJid(),
                "chat",
                chat,
                "found",
                conversation != null);
        if (conversation != null) {
            conversation.setDisplayState(stanzaId);
            service.markReadUpToStanzaId(conversation, stanzaId);
        }
    }

    public void applyKept(final Conversation conversation) {
        final String stanzaId = conversation.getDisplayState();
        if (stanzaId != null) {
            service.markReadUpToStanzaId(conversation, stanzaId);
        }
    }

    public void fetch() {
        connection.call("DisplayedStates", GoGlue::displayedStates, this::onDisplayedStates);
    }

    private void onDisplayedStates(final ResultHandler.Result result) {
        final var account = getAccount();
        if (!result.ok()) {
            BisatLog.d(
                    "mds_fetch_failed",
                    "account",
                    account.getJid().asBareJid(),
                    "code",
                    result.error().code());
            return;
        }
        try {
            final var array = new JSONArray(result.value());
            for (int i = 0; i < array.length(); i++) {
                final var item = array.getJSONObject(i);
                apply(item.optString("chat"), item.optString("stanzaId"));
            }
        } catch (final JSONException e) {
            BisatLog.w(
                    "glue_result_bad", "account", account.getJid().asBareJid(), "op", result.op());
        }
    }

    public void displayed(final Message message) {
        if (!Config.MESSAGE_DISPLAYED_SYNCHRONIZATION
                || Strings.isNullOrEmpty(message.getServerMsgId())
                || !(message.getConversation() instanceof Conversation)) {
            return;
        }
        final String json = DisplayedManager.messageJson(message);
        connection.call("SetDisplayed", glue -> glue.setDisplayed(json), this::onSetDisplayed);
    }

    private void onSetDisplayed(final ResultHandler.Result result) {
        BisatLog.d(
                "mds_set",
                "account",
                getAccount().getJid().asBareJid(),
                "result",
                result.ok() ? "ok" : result.error().code());
    }
}
