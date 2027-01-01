package com.siproxygo.bisat;

import com.google.common.base.Strings;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
import com.siproxygo.entities.MucOptions;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.utils.StringUtils;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.xmpp.manager.BookmarkManager;
import com.siproxygo.xmpp.manager.DiscoManager;
import com.siproxygo.xmpp.manager.MultiUserChatManager;
import com.siproxygo.android.model.ImmutableBookmark;
import com.siproxygo.android.xmpp.model.data.Data;
import com.siproxygo.android.xmpp.model.disco.info.Identity;
import com.siproxygo.android.xmpp.model.disco.info.InfoQuery;
import com.siproxygo.android.xmpp.model.muc.Item;
import com.siproxygo.android.xmpp.model.stanza.Presence;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class RoomHandler {

    private final XmppConnectionService service;
    private final Account account;
    private final XmppConnection connection;

    public RoomHandler(
            final XmppConnectionService service,
            final Account account,
            final XmppConnection connection) {
        this.service = service;
        this.account = account;
        this.connection = connection;
    }

    public void handle(final String kind, final String json) {
        final JSONObject event = EventPipe.parse(kind, json, jid());
        if (event == null) {
            return;
        }
        final Jid room = EventPipe.jidOrNull(event.optString("room"));
        BisatLog.d("glue_event", "kind", kind, "account", jid(), "room", room);
        if (room == null || !room.isBareJid()) {
            BisatLog.w("glue_room_bad", "kind", kind, "account", jid());
            return;
        }
        if (kind.equals("roomInvite")) {
            invite(room, event);
            return;
        }
        final Conversation conversation = service.find(account, room);
        if (conversation != null
                && conversation.getMode() == Conversation.MODE_SINGLE
                && kind.equals("roomJoined")) {
            conversation.setMode(Conversation.MODE_MULTI);
            service.databaseBackend.updateConversation(conversation);
            BisatLog.d("glue_room_mode_multi", "account", jid(), "room", room);
        }
        if (conversation == null || conversation.getMode() != Conversation.MODE_MULTI) {
            BisatLog.d("glue_room_unknown", "kind", kind, "account", jid(), "room", room);
            return;
        }
        final MucOptions mucOptions = conversation.getMucOptions();
        switch (kind) {
            case "roomJoined" -> joined(conversation, mucOptions, event);
            case "roomLeft" -> left(mucOptions, event);
            case "occupant" -> occupant(conversation, mucOptions, event);
            case "roomSubject" -> subject(conversation, mucOptions, event);
            case "roomStanzaId" -> stanzaId(conversation, event);
            case "roomInfoChanged" -> infoChanged(conversation, event);
            case "roomConfigChanged" -> {
                mucOptions.configChanged();
                service.updateConversationUi();
            }
        }
    }

    private void invite(final Jid room, final JSONObject event) {
        final Jid from = EventPipe.jidOrNull(event.optString("from"));
        if (from == null) {
            BisatLog.w("glue_room_bad", "kind", "roomInvite", "account", jid());
            return;
        }
        connection
                .getManager(MultiUserChatManager.class)
                .handleInvite(
                        new MultiUserChatManager.Invite(
                                room,
                                from,
                                Strings.emptyToNull(event.optString("reason")),
                                Strings.emptyToNull(event.optString("password")),
                                event.optBoolean("direct")));
    }

    private void stanzaId(final Conversation conversation, final JSONObject event) {
        final String id = event.optString("id");
        final Message sent =
                id.isEmpty() ? null : conversation.findMessageWithUuidOrRemoteId(id, null, false);
        if (sent == null) {
            BisatLog.d("glue_status_no_row", "account", jid(), "kind", "roomStanzaId", "id", id);
            return;
        }
        reflected(service, sent, Strings.emptyToNull(event.optString("stanzaId")));
    }

    static void reflected(
            final XmppConnectionService service, final Message sent, final String serverMsgId) {
        if (sent.getServerMsgId() == null) {
            sent.setServerMsgId(serverMsgId);
        }
        service.markMessage(sent, Message.STATUS_SEND_RECEIVED);
    }

    private void joined(
            final Conversation conversation, final MucOptions mucOptions, final JSONObject event) {
        final JSONObject occupant = event.optJSONObject("occupant");
        final var self = occupant == null ? null : user(conversation, mucOptions, occupant);
        if (self == null) {
            BisatLog.w("glue_event_bad", "kind", "roomJoined", "account", jid());
            return;
        }
        discoInfo(conversation, event.optJSONObject("info"));
        self(conversation, mucOptions, self);
        service.updateConversationUi();
        users(conversation, mucOptions, event.optJSONArray("occupants"));
    }

    public void joinResult(final Conversation conversation, final String value) {
        final JSONObject room;
        try {
            room = new JSONObject(value);
        } catch (final JSONException e) {
            BisatLog.w("glue_result_bad", "op", "JoinRoom", "account", jid());
            return;
        }
        discoInfo(conversation, room.optJSONObject("info"));
    }

    private void infoChanged(final Conversation conversation, final JSONObject event) {
        discoInfo(conversation, event.optJSONObject("info"));
        service.updateConversationUi();
    }

    private void discoInfo(final Conversation conversation, final JSONObject info) {
        if (info == null) {
            return;
        }
        final var address = conversation.getAddress().asBareJid();
        final var mucOptions = conversation.getMucOptions();
        final var bookmarkManager = connection.getManager(BookmarkManager.class);
        final var bookmark = bookmarkManager.getBookmark(address);
        final boolean nameMatchesBookmark =
                bookmark != null && StringUtils.equals(bookmark.getName(), mucOptions.getName());
        connection.getManager(DiscoManager.class).put(address, infoQuery(info));
        if (bookmark != null
                && (nameMatchesBookmark || Strings.isNullOrEmpty(bookmark.getName()))
                && StringUtils.changed(bookmark.getName(), mucOptions.getName())) {
            BisatLog.d("glue_room_bookmark_renamed", "account", jid(), "room", address);
            bookmarkManager.create(
                    ImmutableBookmark.builder()
                            .from(bookmark)
                            .name(Strings.emptyToNull(mucOptions.getName()))
                            .build());
        }
    }

    public static InfoQuery infoQuery(final JSONObject info) {
        final List<Identity> identities = new ArrayList<>();
        final JSONArray identityArray = info.optJSONArray("identities");
        for (int i = 0; identityArray != null && i < identityArray.length(); i++) {
            final JSONObject object = identityArray.optJSONObject(i);
            if (object == null) {
                continue;
            }
            final var identity = new Identity();
            identity.setCategory(object.optString("category"));
            identity.setType(object.optString("type"));
            identity.setIdentityName(Strings.emptyToNull(object.optString("name")));
            identity.setAttribute("xml:lang", Strings.emptyToNull(object.optString("lang")));
            identities.add(identity);
        }
        final List<Data> forms = new ArrayList<>();
        final JSONArray formArray = info.optJSONArray("forms");
        for (int i = 0; formArray != null && i < formArray.length(); i++) {
            final JSONObject form = formArray.optJSONObject(i);
            final JSONObject fields = form == null ? null : form.optJSONObject("fields");
            if (fields == null) {
                continue;
            }
            final Map<String, Object> values = new LinkedHashMap<>();
            for (final String name : (Iterable<String>) fields::keys) {
                values.put(name, strings(fields.optJSONArray(name)));
            }
            forms.add(Data.of(values, Strings.emptyToNull(form.optString("type"))));
        }
        return new InfoQuery(
                identities, strings(info.optJSONArray("features")), forms.toArray(new Data[0]));
    }

    private static List<String> strings(final JSONArray array) {
        final List<String> out = new ArrayList<>();
        for (int i = 0; array != null && i < array.length(); i++) {
            out.add(array.optString(i));
        }
        return out;
    }

    private void self(
            final Conversation conversation, final MucOptions mucOptions, final MucOptions.User user) {
        final var current = mucOptions.getSelf().getFullJid();
        if (mucOptions.setSelf(user.asConnectedSelf())) {
            service.databaseBackend.updateConversation(conversation);
        }
        service.persistSelfNick(user, current == null || !current.equals(user.getFullJid()));
        service.getAvatarService().clear(mucOptions);
    }

    private void left(final MucOptions mucOptions, final JSONObject event) {
        final MucOptions.Error error = leftError(event);
        BisatLog.d("glue_room_left", "account", jid(), "cause", event.optString("cause"), "error", error);
        mucOptions.setLeft(event.optString("actor"), event.optString("reason"));
        mucOptions.setError(error);
        service.updateConversationUi();
    }

    static MucOptions.Error leftError(final JSONObject event) {
        return switch (event.optString("cause")) {
            case "requested" -> MucOptions.Error.NONE;
            case "joinFailed" -> joinError(GlueError.of(event));
            case "kicked" -> MucOptions.Error.KICKED;
            case "banned" -> MucOptions.Error.BANNED;
            case "affiliation", "membersOnly" -> MucOptions.Error.MEMBERS_ONLY;
            case "shutdown" -> MucOptions.Error.SHUTDOWN;
            case "destroyed" -> MucOptions.Error.DESTROYED;
            default -> MucOptions.Error.UNKNOWN;
        };
    }

    public static MucOptions.Error joinError(final GlueError error) {
        if (error == null || !"stanza".equals(error.code())) {
            return MucOptions.Error.UNKNOWN;
        }
        return switch (error.condition()) {
            case "conflict" -> MucOptions.Error.NICK_IN_USE;
            case "not-authorized" -> MucOptions.Error.PASSWORD_REQUIRED;
            case "forbidden" -> MucOptions.Error.BANNED;
            case "registration-required" -> MucOptions.Error.MEMBERS_ONLY;
            case "resource-constraint" -> MucOptions.Error.RESOURCE_CONSTRAINT;
            case "remote-server-timeout" -> MucOptions.Error.REMOTE_SERVER_TIMEOUT;
            case "remote-server-not-found" -> MucOptions.Error.SERVER_NOT_FOUND;
            case "gone" -> MucOptions.Error.DESTROYED;
            default -> MucOptions.Error.UNKNOWN;
        };
    }

    private void occupant(
            final Conversation conversation, final MucOptions mucOptions, final JSONObject event) {
        final JSONObject occupant = event.optJSONObject("occupant");
        if (occupant == null) {
            BisatLog.w("glue_event_bad", "kind", "occupant", "account", jid());
            return;
        }
        final var user = user(conversation, mucOptions, occupant);
        if (user == null) {
            return;
        }
        final boolean available = event.optBoolean("available");
        final boolean before = mucOptions.online();
        final int count = mucOptions.getUserCount();
        final var isGeneratedAvatar = Strings.isNullOrEmpty(mucOptions.getAvatar());
        final var tileUserBefore =
                isGeneratedAvatar ? mucOptions.getUsersPreview(5) : Collections.emptyList();
        if (occupant.optBoolean("self")) {
            if (available) {
                self(conversation, mucOptions, user);
            }
        } else if (available) {
            final var previousMembers = mucOptions.getMembers();
            mucOptions.updateUser(user, null);
            connection
                    .getManager(MultiUserChatManager.class)
                    .fetchDeviceIdsIfNeeded(previousMembers, user);
        } else {
            mucOptions.updateUser(user, Presence.Type.UNAVAILABLE);
            service.getAvatarService().clear(user);
        }
        final var tileUserAfter =
                isGeneratedAvatar ? mucOptions.getUsersPreview(5) : Collections.emptyList();
        if (isGeneratedAvatar && !tileUserAfter.equals(tileUserBefore)) {
            service.getAvatarService().clear(mucOptions);
        }
        if (before != mucOptions.online()
                || (mucOptions.online() && count != mucOptions.getUserCount())) {
            service.updateConversationUi();
        } else if (mucOptions.online()) {
            service.updateMucRosterUi();
        }
    }

    private MucOptions.User user(
            final Conversation conversation, final MucOptions mucOptions, final JSONObject occupant) {
        final Jid full = occupantJid(conversation, occupant.optString("nick"));
        if (full == null) {
            return null;
        }
        final String realJid = occupant.optString("jid");
        final String occupantId = occupant.optString("occupantId");
        return new MucOptions.User(
                mucOptions,
                full,
                realJid.isEmpty() ? null : EventPipe.jidOrNull(realJid),
                occupantId.isEmpty() ? null : occupantId,
                Item.roleOrNone(occupant.optString("role")),
                Item.affiliationOrNone(occupant.optString("affiliation")),
                Collections.emptySet());
    }

    private void users(
            final Conversation conversation,
            final MucOptions mucOptions,
            final JSONArray occupants) {
        final int count = mucOptions.getUserCount();
        final List<MucOptions.User> present = new ArrayList<>();
        final Set<Jid> nicks = new HashSet<>();
        for (int i = 0; occupants != null && i < occupants.length(); i++) {
            final JSONObject occupant = occupants.optJSONObject(i);
            if (occupant == null || occupant.optBoolean("self")) {
                continue;
            }
            final var user = user(conversation, mucOptions, occupant);
            if (user != null) {
                present.add(user);
                nicks.add(user.getFullJid());
            }
        }
        boolean left = false;
        for (final var gone : mucOptions.getUsers()) {
            if (gone.getFullJid() != null && !nicks.contains(gone.getFullJid())) {
                mucOptions.updateUser(gone, Presence.Type.UNAVAILABLE);
                service.getAvatarService().clear(gone);
                left = true;
            }
        }
        for (final var user : present) {
            final var previousMembers = mucOptions.getMembers();
            mucOptions.updateUser(user, null);
            connection
                    .getManager(MultiUserChatManager.class)
                    .fetchDeviceIdsIfNeeded(previousMembers, user);
        }
        if (left || count != mucOptions.getUserCount()) {
            service.getAvatarService().clear(mucOptions);
            service.updateConversationUi();
        } else {
            service.updateMucRosterUi();
        }
    }

    private void subject(
            final Conversation conversation, final MucOptions mucOptions, final JSONObject event) {
        if (mucOptions.setSubject(event.optString("subject"))) {
            service.updateConversation(conversation);
        }
        service.updateConversationUi();
    }

    private Jid occupantJid(final Conversation conversation, final String nick) {
        try {
            return conversation.getAddress().asBareJid().withResource(nick);
        } catch (final IllegalArgumentException e) {
            BisatLog.w("glue_room_nick_bad", "account", jid(), "room", conversation.getAddress());
            return null;
        }
    }

    private String jid() {
        return account.getJid().asBareJid().toString();
    }
}
