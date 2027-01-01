package com.siproxygo.xmpp.manager;

import android.util.Log;
import androidx.annotation.NonNull;
import com.google.common.base.Strings;
import com.google.common.collect.Collections2;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Iterables;
import com.google.common.collect.Sets;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;
import com.google.common.util.concurrent.SettableFuture;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import de.gultsch.common.FutureMerger;
import com.siproxygo.AppSettings;
import com.siproxygo.Config;
import com.siproxygo.bisat.BisatLog;
import com.siproxygo.bisat.GlueException;
import com.siproxygo.bisat.GoGlue;
import com.siproxygo.bisat.ResultHandler;
import com.siproxygo.bisat.RoomForm;
import com.siproxygo.bisat.RoomHandler;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Conversational;
import com.siproxygo.entities.MucOptions;
import com.siproxygo.entities.RawBlockable;
import com.siproxygo.entities.RoomInvite;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.utils.CryptoHelper;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.android.model.DynamicTag;
import com.siproxygo.android.model.ImmutableBookmark;
import com.siproxygo.android.xmpp.Entity;
import com.siproxygo.android.xmpp.model.Extension;
import com.siproxygo.android.xmpp.model.muc.Affiliation;
import com.siproxygo.android.xmpp.model.muc.Item;
import com.siproxygo.android.xmpp.model.muc.Role;
import com.siproxygo.android.xmpp.model.pgp.Signed;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public class MultiUserChatManager extends AbstractManager {

    private final XmppConnectionService service;

    private final Set<Conversation> inProgressConferenceJoins = new HashSet<>();
    private final HashMap<Jid, MucOptions> states = new HashMap<>();
    private volatile List<Jid> services = ImmutableList.of();

    public MultiUserChatManager(final XmppConnectionService service, XmppConnection connection) {
        super(service.getApplicationContext(), connection);
        this.service = service;
    }

    public ListenableFuture<Void> join(final Conversation conversation) {
        Log.d(Config.LOGTAG, "join(" + conversation.getAddress() + ")");
        return join(conversation, defaultChannelConfiguration());
    }

    private ListenableFuture<Void> join(
            final Conversation conversation, final Map<String, Object> config) {
        synchronized (this.inProgressConferenceJoins) {
            this.inProgressConferenceJoins.add(conversation);
        }
        if (Config.MUC_LEAVE_BEFORE_JOIN) {
            unavailable(conversation);
        }
        resetState(conversation);
        acceptNonAnonymous(conversation, config);
        return checkConfigurationJoin(conversation, config);
    }

    public MucOptions getOrCreateState(final Conversation conversation) {
        final var address = conversation.getAddress().asBareJid();
        synchronized (this.states) {
            final var existing = this.states.get(address);
            if (existing != null) {
                return existing;
            }
            final var fresh = new MucOptions(conversation);
            final var caps2Hash = fresh.getCaps2Hash();
            if (caps2Hash != null) {
                final var infoQuery = getDatabase().getInfoQuery(caps2Hash);
                if (infoQuery != null
                        && getManager(DiscoManager.class)
                                .loadFromCache(Entity.discoItem(address), null, caps2Hash)) {
                    Log.d(Config.LOGTAG, address + " muc#info came from cache");
                }
            }
            this.states.put(address, fresh);
            return fresh;
        }
    }

    public MucOptions getState(final Jid address) {
        synchronized (this.states) {
            return this.states.get(address);
        }
    }

    private void resetState(final Conversation conversation) {
        synchronized (this.states) {
            this.states.remove(conversation.getAddress().asBareJid());
        }
    }

    public Collection<MucOptions.User> getUsers(
            final MucOptions.IdentifiableUser identifiableUser) {
        synchronized (this.states) {
            return ImmutableList.copyOf(
                    Collections2.filter(
                            Collections2.transform(
                                    this.states.values(), s -> s.getUser(identifiableUser)),
                            Objects::nonNull));
        }
    }

    public ListenableFuture<Void> joinFollowingInvite(final Conversation conversation) {
        return Futures.transform(
                join(conversation),
                v -> {
                    final var bookmark =
                            getManager(BookmarkManager.class)
                                    .getBookmark(conversation.getAddress().asBareJid());
                    if (bookmark != null) {
                        if (bookmark.isAutoJoin()) {
                            return null;
                        }
                        getManager(BookmarkManager.class)
                                .create(
                                        ImmutableBookmark.builder()
                                                .from(bookmark)
                                                .isAutoJoin(true)
                                                .build());
                    } else {
                        getManager(BookmarkManager.class).save(conversation, null);
                    }
                    return null;
                },
                MoreExecutors.directExecutor());
    }

    private ListenableFuture<Void> checkConfigurationJoin(
            final Conversation conversation, final Map<String, Object> config) {
        final Account account = conversation.getAccount();
        final MucOptions mucOptions = getOrCreateState(conversation);
        if (mucOptions.nonanonymous()
                && !mucOptions.membersOnly()
                && !conversation.isAcceptNonAnonymous()) {
            synchronized (this.inProgressConferenceJoins) {
                this.inProgressConferenceJoins.remove(conversation);
            }
            mucOptions.setError(MucOptions.Error.NON_ANONYMOUS);
            service.updateConversationUi();
            return Futures.immediateVoidFuture();
        }
        final Jid joinJid = mucOptions.getSelf().getFullJid();
        Log.d(
                Config.LOGTAG,
                account.getJid().asBareJid().toString()
                        + ": joining conversation "
                        + joinJid.toString());
        final String room = joinJid.asBareJid().toString();
        final String nick = joinJid.getResource();
        final String options = joinOptions(conversation, mucOptions, config);
        final SettableFuture<Void> joined = SettableFuture.create();
        connection.call(
                "JoinRoom",
                glue -> glue.joinRoom(room, nick, options),
                result -> {
                    synchronized (this.inProgressConferenceJoins) {
                        this.inProgressConferenceJoins.remove(conversation);
                    }
                    if (result.ok()) {
                        connection.rooms().joinResult(conversation, result.value());
                        this.service.sendUnsentMessages(conversation);
                        joined.set(null);
                        return;
                    }
                    Log.d(
                            Config.LOGTAG,
                            account.getJid().asBareJid()
                                    + ": could not join "
                                    + room
                                    + " "
                                    + result.error());
                    if (!ResultHandler.NOT_CONNECTED.equals(result.error())
                            && !ResultHandler.STOPPED.equals(result.error())) {
                        mucOptions.setError(RoomHandler.joinError(result.error()));
                        service.updateConversationUi();
                    }
                    joined.setException(new GlueException(result.error()));
                });
        if (!joinJid.equals(conversation.getAddress())) {
            conversation.setContactJid(joinJid);
            getDatabase().updateConversation(conversation);
        }

        if (mucOptions.isPrivateAndNonAnonymous()) {
            fetchMembers(conversation);
        }
        return joined;
    }

    private static String joinOptions(
            final Conversation conversation,
            final MucOptions mucOptions,
            final Map<String, Object> config) {
        final var options = new JsonObject();
        if (mucOptions.getPassword() != null) {
            options.addProperty("password", mucOptions.getPassword());
        }
        final long since = conversation.getLastMessageTransmitted().timestamp();
        if (since > 0) {
            options.addProperty("since", since);
        }
        options.add("config", formJson(modifyBestInteroperability(config)));
        return options.toString();
    }

    private static JsonObject formJson(final Map<String, Object> config) {
        final var fields = new JsonArray();
        for (final var entry : config.entrySet()) {
            final var value = entry.getValue();
            final var values = new JsonArray();
            if (value instanceof List<?> list) {
                list.forEach(v -> values.add(v.toString()));
            } else {
                values.add(value instanceof Boolean b ? (b ? "1" : "0") : value.toString());
            }
            final var field = new JsonObject();
            field.addProperty("var", entry.getKey());
            field.add("values", values);
            fields.add(field);
        }
        final var form = new JsonObject();
        form.add("fields", fields);
        return form;
    }

    public ListenableFuture<Conversation> createPrivateGroupChat(
            final String name, final Collection<Jid> addresses) {
        final var service = getService();
        if (service == null) {
            return Futures.immediateFailedFuture(new IllegalStateException("No MUC service found"));
        }
        final var address = Jid.ofLocalAndDomain(CryptoHelper.pronounceable(), service);
        final var conversation =
                this.service.findOrCreateConversation(getAccount(), address, true, false, true);
        final var join =
                this.join(conversation, configWithName(defaultGroupChatConfiguration(), name));


        return Futures.transform(
                join,
                c -> {
                    for (var invitee : addresses) {
                        Futures.addCallback(
                                this.service.invite(conversation, invitee),
                                new FutureCallback<>() {
                                    @Override
                                    public void onSuccess(final Void result) {}

                                    @Override
                                    public void onFailure(@NonNull final Throwable t) {
                                        Log.d(Config.LOGTAG, "could not invite " + invitee, t);
                                    }
                                },
                                MoreExecutors.directExecutor());
                    }
                    final var account = getAccount();
                    for (final var presence : account.getSelfContact().getPresences()) {
                        Jid other = presence.getFrom();
                        Log.d(
                                Config.LOGTAG,
                                account.getJid().asBareJid()
                                        + ": sending direct invite to "
                                        + other);
                        this.service.directInvite(conversation, other);
                    }
                    getManager(BookmarkManager.class).save(conversation, name);
                    return conversation;
                },
                MoreExecutors.directExecutor());
    }

    public ListenableFuture<Conversation> createPublicChannel(
            final Jid address, final String name) {

        final var conversation =
                this.service.findOrCreateConversation(getAccount(), address, true, false, true);

        final var join =
                this.join(conversation, configWithName(defaultChannelConfiguration(), name));

        return Futures.transform(
                join,
                v -> {
                    getManager(BookmarkManager.class).save(conversation, name);
                    return conversation;
                },
                MoreExecutors.directExecutor());
    }

    public void leave(final Conversation conversation) {
        getManager(DiscoManager.class).clear(conversation.getAddress().asBareJid());
        resetState(conversation);
        unavailable(conversation);
    }

    public void handleInvite(final Invite invite) {
        final var account = getAccount();
        final var self = account.getJid().asBareJid();
        if (getManager(BlockingManager.class).isBlocked(invite.by)) {
            BisatLog.d("glue_invite_blocked", "account", self, "room", invite.to, "by", invite.by);
            return;
        }
        if (!isContact(invite.by) && !new AppSettings(context).isAcceptInvitesFromStrangers()) {
            BisatLog.d("glue_invite_stranger", "account", self, "room", invite.to, "by", invite.by);
            return;
        }
        final var db = service.databaseBackend;
        final var open = db.findOpenInvite(account, invite.to, invite.by);
        final RoomInvite row;
        if (open != null) {
            open.received(invite.by, invite.reason, invite.password, invite.direct);
            db.updateInvite(open);
            row = open;
        } else {
            row =
                    new RoomInvite(
                            account.getUuid(),
                            invite.to,
                            invite.by,
                            invite.reason,
                            invite.password,
                            invite.direct);
            db.insertInvite(row);
        }
        service.getNotificationService().notifyInvite(row);
        BisatLog.d(
                "glue_invite_stored",
                "account",
                self,
                "room",
                invite.to,
                "by",
                invite.by,
                "new",
                open == null);
        service.updateConversationUi();
    }

    private boolean isContact(final Jid address) {
        final var contact =
                getManager(RosterManager.class).getContactFromContactList(address.asBareJid());
        return contact != null && contact.showInContactList();
    }

    private RoomInvite openRow(final RoomInvite shown, final String action) {
        final var row = service.databaseBackend.findInvite(shown.getUuid());
        if (row == null || !RoomInvite.STATE_OPEN.equals(row.getState())) {
            BisatLog.d(
                    "invite_not_open",
                    "account",
                    getAccount().getJid().asBareJid(),
                    "room",
                    shown.getRoom(),
                    "action",
                    action,
                    "state",
                    row == null ? null : row.getState());
            return null;
        }
        return row;
    }

    public void joinInvite(final RoomInvite shown) {
        connection.post(() -> joinOpenInvite(shown));
    }

    public void rejectInvite(final RoomInvite shown) {
        connection.post(() -> rejectOpenInvite(shown));
    }

    public void blockInvite(final RoomInvite shown) {
        connection.post(() -> blockOpenInvite(shown));
    }

    public void inviteAction(final String uuid, final String action) {
        connection.post(
                () -> {
                    final var invite = service.databaseBackend.findInvite(uuid);
                    if (invite == null || !getAccount().getUuid().equals(invite.getAccount())) {
                        BisatLog.d(
                                "invite_action_unknown",
                                "account",
                                getAccount().getJid().asBareJid(),
                                "action",
                                action,
                                "invite",
                                uuid);
                        return;
                    }
                    if (RoomInvite.KIND_CONTACT.equals(invite.getKind())) {
                        getManager(PresenceManager.class).inviteAction(uuid, action);
                    } else if (XmppConnectionService.ACTION_JOIN_INVITE.equals(action)) {
                        joinOpenInvite(invite);
                    } else if (XmppConnectionService.ACTION_REJECT_INVITE.equals(action)) {
                        rejectOpenInvite(invite);
                    } else if (XmppConnectionService.ACTION_BLOCK_INVITE.equals(action)) {
                        blockOpenInvite(invite);
                    }
                });
    }


    private void joinOpenInvite(final RoomInvite shown) {
        final var invite = openRow(shown, "join");
        if (invite == null) {
            return;
        }
        final var self = getAccount().getJid().asBareJid();
        final var c = service.findOrCreateConversation(getAccount(), invite.getRoom(), true, false);
        c.getMucOptions().setPassword(invite.getPassword());
        service.databaseBackend.updateConversation(c);
        Futures.addCallback(
                joinFollowingInvite(c),
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(final Void unused) {
                        final var still = openRow(invite, "join");
                        if (still == null) {
                            return;
                        }
                        closeInvite(still, RoomInvite.STATE_JOINED);
                        BisatLog.d("invite_join", "account", self, "room", invite.getRoom());
                    }

                    @Override
                    public void onFailure(@NonNull final Throwable t) {
                        BisatLog.d(
                                "invite_join_failed",
                                "account",
                                self,
                                "room",
                                invite.getRoom(),
                                "code",
                                t instanceof GlueException ge ? ge.error().code() : t.toString());
                    }
                },
                MoreExecutors.directExecutor());
    }

    private void rejectOpenInvite(final RoomInvite shown) {
        final var invite = openRow(shown, "reject");
        if (invite == null) {
            return;
        }
        final boolean decline = !invite.isDirect() && isContact(invite.getInviter());
        final var room = invite.getRoom().toString();
        if (decline) {
            final var inviter = invite.getInviter().toString();
            connection.call(
                    "DeclineInvite", glue -> glue.declineInvite(room, inviter, ""), null);
        } else {
            connection.call("DismissInvite", glue -> glue.dismissInvite(room), null);
        }
        closeInvite(invite, RoomInvite.STATE_REJECTED);
        BisatLog.d(
                "invite_reject",
                "account",
                getAccount().getJid().asBareJid(),
                "room",
                invite.getRoom(),
                "decline",
                decline);
    }

    private void blockOpenInvite(final RoomInvite shown) {
        final var invite = openRow(shown, "block");
        if (invite == null) {
            return;
        }
        final var account = getAccount();
        final Jid sender =
                invite.isDirect() ? invite.getInviter().asBareJid() : invite.getRoom().asBareJid();
        getManager(BlockingManager.class).block(new RawBlockable(account, sender), false, null);
        connection.call(
                "DismissInvite", glue -> glue.dismissInvite(invite.getRoom().toString()), null);
        closeInvite(invite, RoomInvite.STATE_BLOCKED);
        BisatLog.d(
                "invite_block",
                "account",
                account.getJid().asBareJid(),
                "room",
                invite.getRoom(),
                "blocked",
                sender);
    }

    private void closeInvite(final RoomInvite invite, final String state) {
        invite.setState(state);
        service.databaseBackend.updateInvite(invite);
        service.getNotificationService().cancelInvite(invite);
        service.updateConversationUi();
    }

    public void fetchDeviceIdsIfNeeded(
            final Collection<Jid> previousMembers, final MucOptions.User user) {
        final var real = user.getRealJid();
        if (real == null) {
            return;
        }
        final var contact = user.getContact();
        final var mucOptions = user.getMucOptions();
        final var axolotlService = connection.getAxolotlService();
        if (!previousMembers.contains(real)
                && mucOptions.isPrivateAndNonAnonymous()
                && (contact == null || !contact.mutualPresenceSubscription())
                && axolotlService.hasEmptyDeviceList(real)) {
            axolotlService.fetchDeviceIds(real);
        }
    }

    public void resendPresence(final Conversation conversation) {
        final MucOptions mucOptions = getOrCreateState(conversation);
        if (mucOptions.online()) {
            available(mucOptions.getSelf().getFullJid(), mucOptions.nonanonymous());
        }
    }

    private void available(
            final Jid address, final boolean nonAnonymous, final Extension... extensions) {
        final var presenceManager = getManager(PresenceManager.class);
        final var account = getAccount();
        final String pgpSignature = account.getPgpSignature();
        if (nonAnonymous && pgpSignature != null) {
            final String message = account.getPresenceStatusMessage();
            presenceManager.available(
                    address, message, combine(extensions, new Signed(pgpSignature)));
        } else {
            presenceManager.available(address, extensions);
        }
    }

    public void unavailable(final Conversation conversation) {
        final String room = conversation.getAddress().asBareJid().toString();
        connection.call("LeaveRoom", glue -> glue.leaveRoom(room, ""), null);
    }

    private static Extension[] combine(final Extension[] extensions, final Extension extension) {
        return new ImmutableList.Builder<Extension>()
                .addAll(Arrays.asList(extensions))
                .add(extension)
                .build()
                .toArray(new Extension[0]);
    }

    public ListenableFuture<RoomForm> fetchConfiguration(final Conversation conversation) {
        final var room = conversation.getAddress().asBareJid().toString();
        final var future = SettableFuture.<RoomForm>create();
        connection.call(
                "RoomConfig",
                glue -> glue.roomConfig(room),
                result -> {
                    if (!result.ok()) {
                        future.setException(new IllegalStateException(result.error().shortText()));
                        return;
                    }
                    try {
                        future.set(RoomForm.parse(result.value()));
                    } catch (final JSONException e) {
                        future.setException(e);
                    }
                });
        return future;
    }

    public ListenableFuture<Void> pushConfiguration(
            final Conversation conversation, final Map<String, Object> input) {
        final var room = conversation.getAddress().asBareJid().toString();
        final var configuration = modifyBestInteroperability(input);
        acceptNonAnonymous(conversation, configuration);
        return callForVoid(
                "SetRoomConfig",
                glue -> glue.setRoomConfig(room, formJson(configuration).toString()));
    }

    private void acceptNonAnonymous(
            final Conversation conversation, final Map<String, Object> config) {
        if (config.get("muc#roomconfig_whois") instanceof String whois && whois.equals("anyone")) {
            conversation.setAcceptNonAnonymous(true);
            service.updateConversation(conversation);
        }
    }

    public ListenableFuture<Void> fetchMembers(final Conversation conversation) {
        final var futures =
                Collections2.transform(
                        Arrays.asList(Affiliation.OWNER, Affiliation.ADMIN, Affiliation.MEMBER),
                        a -> fetchAffiliations(conversation, a));
        ListenableFuture<List<MucOptions.User>> future = FutureMerger.allAsList(futures);
        return Futures.transform(
                future,
                members -> {
                    setMembers(conversation, members);
                    return null;
                },
                MoreExecutors.directExecutor());
    }

    private void setMembers(final Conversation conversation, final List<MucOptions.User> users) {
        final var mucOptions = this.getOrCreateState(conversation);
        final var previousMembers = mucOptions.getMembers();
        for (final var user : users) {
            if (user.realJidMatchesAccount()) {
                continue;
            }
            mucOptions.updateUser(user);
            fetchDeviceIdsIfNeeded(previousMembers, user);
        }
        final var members = mucOptions.getMembersWithDomains();
        final var previousCryptoTargets = conversation.getAcceptedCryptoTargets();
        final var cryptoTargets =
                ImmutableSet.copyOf(
                        Collections2.filter(
                                previousCryptoTargets,
                                t -> members.contains(t) || members.contains(t.getDomain())));
        if (!previousCryptoTargets.equals(cryptoTargets)) {
            Log.d(
                    Config.LOGTAG,
                    getAccount().getJid().asBareJid()
                            + ": removed crypto targets from "
                            + conversation.getName());
            conversation.setAcceptedCryptoTargets(cryptoTargets);
            getDatabase().updateConversation(conversation);
        }
        if (Strings.isNullOrEmpty(mucOptions.getAvatar())) {
            this.service.getAvatarService().clear(mucOptions);
        }
        this.service.updateMucRosterUi();
        this.service.updateConversationUi();
    }

    public ListenableFuture<Collection<MucOptions.User>> fetchBanned(
            final Conversation conversation) {
        return fetchAffiliations(conversation, Affiliation.OUTCAST);
    }

    private ListenableFuture<Collection<MucOptions.User>> fetchAffiliations(
            final Conversation conversation, final Affiliation affiliation) {
        final var room = conversation.getAddress().asBareJid().toString();
        final var affiliationName = affiliation.name().toLowerCase(Locale.ROOT);
        final var future = SettableFuture.<Collection<MucOptions.User>>create();
        connection.call(
                "Members",
                glue -> glue.members(room, affiliationName),
                result -> {
                    if (!result.ok()) {
                        future.setException(new IllegalStateException(result.error().shortText()));
                        return;
                    }
                    try {
                        future.set(membersOf(conversation, new JSONArray(result.value())));
                    } catch (final JSONException e) {
                        future.setException(e);
                    }
                });
        return future;
    }

    private static Collection<MucOptions.User> membersOf(
            final Conversation conversation, final JSONArray occupants) throws JSONException {
        final var mucOptions = conversation.getMucOptions();
        final List<MucOptions.User> users = new ArrayList<>();
        for (int i = 0; i < occupants.length(); i++) {
            final JSONObject occupant = occupants.getJSONObject(i);
            final Jid realJid =
                    Jid.Invalid.getNullForInvalid(Jid.ofOrInvalid(occupant.optString("jid")));
            if (realJid == null) {
                continue;
            }
            users.add(
                    new MucOptions.User(
                            mucOptions,
                            null,
                            realJid,
                            null,
                            Item.roleOrNone(occupant.optString("role")),
                            Item.affiliationOrNone(occupant.optString("affiliation")),
                            Collections.emptySet()));
        }
        return users;
    }

    public ListenableFuture<Void> changeUsername(
            final Conversation conversation, final String username) {
        final var bookmark =
                getManager(BookmarkManager.class)
                        .getBookmark(conversation.getAddress().asBareJid());
        final MucOptions options = getOrCreateState(conversation);
        final Jid joinJid = options.createJoinJid(username);
        if (joinJid == null) {
            return Futures.immediateFailedFuture(new IllegalArgumentException());
        }

        if (options.online()) {
            final SettableFuture<Void> renameFuture = SettableFuture.create();
            final String room = joinJid.asBareJid().toString();
            final String nick = joinJid.getResource();
            connection.call(
                    "SetRoomNick",
                    glue -> glue.setRoomNick(room, nick),
                    result -> {
                        if (result.ok()) {
                            renameFuture.set(null);
                        } else {
                            renameFuture.setException(
                                    new IllegalStateException(result.error().shortText()));
                        }
                    });

            if (username.equals(MucOptions.defaultNick(getAccount()))
                    && bookmark != null
                    && bookmark.getNick() != null) {
                Log.d(
                        Config.LOGTAG,
                        getAccount().getJid().asBareJid()
                                + ": removing nick from bookmark for "
                                + bookmark.getAddress());
                getManager(BookmarkManager.class)
                        .create(ImmutableBookmark.builder().from(bookmark).nick(null).build());
            }
            return renameFuture;
        } else {
            conversation.setContactJid(joinJid);
            getDatabase().updateConversation(conversation);
            if (bookmark != null) {
                getManager(BookmarkManager.class)
                        .create(ImmutableBookmark.builder().from(bookmark).nick(username).build());
            }
            join(conversation);
            return Futures.immediateVoidFuture();
        }
    }

    public void checkMucRequiresRename(final Conversation conversation) {
        final var options = getOrCreateState(conversation);
        if (!options.online()) {
            return;
        }
        final String current = options.getActualNick();
        final String proposed = options.getProposedNickPure();
        if (current == null || current.equals(proposed)) {
            return;
        }
        Log.d(
                Config.LOGTAG,
                String.format(
                        "%s: muc rename required %s (was: %s)",
                        getAccount().getJid().asBareJid(), proposed, current));
        changeUsername(conversation, proposed);
    }

    public void setPassword(final Conversation conversation, final String password) {
        final var bookmark =
                getManager(BookmarkManager.class)
                        .getBookmark(conversation.getAddress().asBareJid());
        this.getOrCreateState(conversation).setPassword(password);
        if (bookmark != null) {
            getManager(BookmarkManager.class)
                    .create(
                            ImmutableBookmark.builder()
                                    .from(bookmark)
                                    .isAutoJoin(true)
                                    .password(password)
                                    .build());
        }
        getDatabase().updateConversation(conversation);
        this.join(conversation);
    }

    public ListenableFuture<Void> destroy(final Jid address) {
        final var room = address.toString();
        return callForVoid("DestroyRoom", glue -> glue.destroyRoom(room, ""));
    }

    public ListenableFuture<Void> setAffiliation(
            final Conversation conversation,
            final Affiliation affiliation,
            final Jid user,
            final String reason) {
        final var room = conversation.getAddress().asBareJid().toString();
        final var bareUser = user.asBareJid().toString();
        final var affiliationName = affiliation.name().toLowerCase(Locale.ROOT);
        final var future =
                callForVoid(
                        "SetAffiliation",
                        glue -> glue.setAffiliation(room, bareUser, affiliationName, reason));
        return Futures.transform(
                future,
                ok -> {
                    final var mucOptions = getOrCreateState(conversation);
                    mucOptions.changeAffiliation(user, affiliation);
                    service.getAvatarService().clear(mucOptions);
                    return null;
                },
                MoreExecutors.directExecutor());
    }

    public ListenableFuture<Void> setRole(
            final Jid address, final Role role, final String nick, final String reason) {
        final var room = address.toString();
        final var roleName = role.name().toLowerCase(Locale.ROOT);
        return callForVoid("SetRole", glue -> glue.setRole(room, nick, roleName, reason));
    }

    public ListenableFuture<Void> requestVoice(final Conversation conversation) {
        final var room = conversation.getAddress().asBareJid().toString();
        return callForVoid("RequestVoice", glue -> glue.requestVoice(room));
    }

    public void setSubject(final Conversation conversation, final String subject) {
        final String room = conversation.getAddress().asBareJid().toString();
        connection.call("SetRoomSubject", glue -> glue.setRoomSubject(room, subject), null);
    }

    public ListenableFuture<Void> invite(final Conversation conversation, final Jid address) {
        Log.d(
                Config.LOGTAG,
                conversation.getAccount().getJid().asBareJid()
                        + ": inviting "
                        + address
                        + " to "
                        + conversation.getAddress().asBareJid());
        final var bare = address.asBareJid();
        final var state = getOrCreateState(conversation);
        final var user = state.getUser(MucOptions.IdentifiableUser.realAddress(bare));
        if (!state.membersOnly() || (user != null && user.ranks(Affiliation.MEMBER))) {
            return directInvite(conversation, bare);
        }
        Log.d(Config.LOGTAG, "changing affiliation of invitee to " + Affiliation.MEMBER);
        return Futures.transformAsync(
                setAffiliation(conversation, Affiliation.MEMBER, bare, ""),
                ok -> directInvite(conversation, bare),
                MoreExecutors.directExecutor());
    }

    public ListenableFuture<Void> directInvite(final Conversation conversation, final Jid address) {
        final var room = conversation.getAddress().asBareJid().toString();
        final var password = Strings.nullToEmpty(getOrCreateState(conversation).getPassword());
        final var to = address.toString();
        BisatLog.d("room_invite_send", "account", getAccount().getJid().asBareJid(), "room", room, "to", to);
        return callForVoid("DirectInvite", glue -> glue.directInvite(room, to, password, ""));
    }

    public boolean isJoinInProgress(final Conversation conversation) {
        synchronized (this.inProgressConferenceJoins) {
            if (conversation.getMode() == Conversational.MODE_MULTI) {
                final boolean inProgress = this.inProgressConferenceJoins.contains(conversation);
                if (inProgress) {
                    Log.d(
                            Config.LOGTAG,
                            getAccount().getJid().asBareJid()
                                    + ": holding back message to group. join in progress");
                }
                return inProgress;
            } else {
                return false;
            }
        }
    }

    public void clearInProgress() {
        synchronized (this.inProgressConferenceJoins) {
            this.inProgressConferenceJoins.clear();
        }
    }

    public Jid getService() {
        return Iterables.getFirst(this.getServices(), null);
    }

    public List<Jid> getServices() {
        return this.services;
    }

    public void requestServices() {
        connection.call("RoomServices", GoGlue::roomServices, this::onRoomServices);
    }

    private void onRoomServices(final ResultHandler.Result result) {
        final var jid = getAccount().getJid().asBareJid();
        final var builder = new ImmutableList.Builder<Jid>();
        if (result.ok()) {
            try {
                final var array = new JSONArray(result.value());
                for (int i = 0; i < array.length(); i++) {
                    final var service =
                            Jid.Invalid.getNullForInvalid(Jid.ofOrInvalid(array.optString(i)));
                    if (service != null) {
                        builder.add(service);
                    }
                }
            } catch (final JSONException e) {
                BisatLog.w("glue_result_bad", "account", jid, "op", result.op());
            }
        }
        this.services = builder.build();
        BisatLog.d(
                "glue_room_services",
                "account",
                jid,
                "error",
                result.error(),
                "services",
                this.services);
    }

    public static MucOptions.User itemToUser(
            final Conversation conference,
            final com.siproxygo.android.xmpp.model.muc.Item item) {
        return itemToUser(conference, item, null, null, Collections.emptySet());
    }

    public static MucOptions.User itemToUser(
            final Conversation conference,
            final com.siproxygo.android.xmpp.model.muc.Item item,
            final Jid from,
            final String occupantId,
            final Set<DynamicTag.Hat> hats) {
        final var affiliation = item.getAffiliation();
        final var role = item.getRole();
        final Jid fullAddress;
        if (from != null && from.isFullJid()) {
            fullAddress = from;
        } else {
            fullAddress = null;
        }
        final Jid realJid = Jid.Invalid.getNullForInvalid(item.getAttributeAsJid("jid"));
        return new MucOptions.User(
                conference.getMucOptions(),
                fullAddress,
                realJid,
                occupantId,
                role,
                affiliation,
                hats);
    }

    private static Jid ofNick(final Conversation conversation, final String nick) {
        try {
            return conversation.getAddress().withResource(nick);
        } catch (final IllegalArgumentException e) {
            return null;
        }
    }

    private static Map<String, Object> modifyBestInteroperability(
            final Map<String, Object> unmodified) {
        final var builder = new ImmutableMap.Builder<String, Object>();

        if (unmodified.get("muc#roomconfig_moderatedroom") instanceof Boolean moderated) {
            builder.put("members_by_default", !moderated);
        }
        if (unmodified.get("muc#roomconfig_allowpm") instanceof String allowPm) {
            final boolean allow = "anyone".equals(allowPm);
            builder.put("allow_private_messages", allow);
            builder.put("allow_private_messages_from_visitors", allow ? "anyone" : "nobody");
        }

        if (unmodified.get("muc#roomconfig_allowinvites") instanceof Boolean allowInvites) {
            builder.put(
                    "{http://prosody.im/protocol/muc}roomconfig_allowmemberinvites", allowInvites);
        }
        builder.putAll(unmodified);
        return builder.buildKeepingLast();
    }

    public void resetChatStates() {
        synchronized (this.states) {
            for (var state : this.states.values()) {
                state.resetChatState();
            }
        }
    }

    private static Map<String, Object> configWithName(
            final Map<String, Object> unmodified, final String name) {
        if (Strings.isNullOrEmpty(name)) {
            return unmodified;
        }
        return new ImmutableMap.Builder<String, Object>()
                .putAll(unmodified)
                .put("muc#roomconfig_roomname", name)
                .buildKeepingLast();
    }

    public static Map<String, Object> defaultGroupChatConfiguration() {
        return new ImmutableMap.Builder<String, Object>()
                .put("muc#roomconfig_persistentroom", true)
                .put("muc#roomconfig_membersonly", true)
                .put("muc#roomconfig_publicroom", false)
                .put("muc#roomconfig_whois", "anyone")
                .put("muc#roomconfig_changesubject", false)
                .put("muc#roomconfig_allowinvites", false)
                .put("muc#roomconfig_enablearchiving", true)
                .put("mam", true)
                .put("muc#roomconfig_mam", true)
                .put("muc#roomconfig_enablelogging", false)
                .buildOrThrow();
    }

    public static Map<String, Object> defaultChannelConfiguration() {
        return new ImmutableMap.Builder<String, Object>()
                .put("muc#roomconfig_persistentroom", true)
                .put("muc#roomconfig_membersonly", false)
                .put("muc#roomconfig_publicroom", true)
                .put("muc#roomconfig_whois", "moderators")
                .put("muc#roomconfig_changesubject", false)
                .put("muc#roomconfig_enablearchiving", true)
                .put("mam", true)
                .put("muc#roomconfig_mam", true)
                .buildOrThrow();
    }

    public record Invite(Jid to, Jid by, String reason, String password, boolean direct) {}
}
