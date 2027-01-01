package com.siproxygo.xmpp.manager;

import android.util.Log;
import com.google.common.base.Strings;
import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.Collections2;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Multimap;
import com.siproxygo.AppSettings;
import com.siproxygo.Config;
import com.siproxygo.android.Device;
import com.siproxygo.bisat.BisatLog;
import com.siproxygo.entities.Contact;
import com.siproxygo.entities.RawBlockable;
import com.siproxygo.entities.RoomInvite;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.android.xmpp.model.Extension;
import com.siproxygo.android.xmpp.model.idle.Idle;
import com.siproxygo.android.xmpp.model.stanza.Presence;
import java.time.Instant;
import java.util.List;

public class PresenceManager extends AbstractManager {

    private final XmppConnectionService service;
    private final AppSettings appSettings;

    private final Multimap<Jid, Presence> presences = ArrayListMultimap.create();

    public PresenceManager(final XmppConnectionService service, final XmppConnection connection) {
        super(service.getApplicationContext(), connection);
        this.appSettings = new AppSettings(service.getApplicationContext());
        this.service = service;
    }

    public void handlePresence(
            final Jid from,
            final boolean available,
            final String show,
            final String status,
            final long since) {
        if (available) {
            this.handleAvailablePresence(from, show, status, since);
        } else {
            this.handleUnavailablePresence(from);
        }
        this.service.updateRosterUi();
    }

    private void handleAvailablePresence(
            final Jid from, final String show, final String status, final long since) {
        final var contact = getManager(RosterManager.class).getContact(from);
        final int sizeBefore = contact.getPresences().size();
        final var presence = new Presence();
        presence.setFrom(from);
        presence.setAvailability(Presence.Availability.valueOfShown(show));
        presence.setStatus(status);
        if (since > 0) {
            presence.addExtension(new Idle(Instant.ofEpochMilli(since)));
        }

        synchronized (this.presences) {
            remove(this.presences, from);
            this.presences.put(from.asBareJid(), presence);
        }

        final boolean online = sizeBefore < contact.getPresences().size();
        this.service.onContactStatusChanged.onContactStatusChanged(contact, online);
    }

    private void handleUnavailablePresence(final Jid from) {
        final var contact = this.getManager(RosterManager.class).getContact(from);
        synchronized (this.presences) {
            if (from.isBareJid()) {
                this.presences.removeAll(from.asBareJid());
            } else {
                remove(this.presences, from);
            }
        }
        this.service.onContactStatusChanged.onContactStatusChanged(contact, false);
    }

    public void handleSubscriptionRequest(
            final Jid from, final String statusMessage, final String nick) {
        final var account = getAccount();
        final var contact = this.getManager(RosterManager.class).getContact(from);
        if (contact.isBlocked()) {
            Log.d(
                    Config.LOGTAG,
                    account.getJid().asBareJid()
                            + ": ignoring 'subscribe' presence from blocked "
                            + from);
            this.service.updateRosterUi();
            return;
        }
        if (!Strings.isNullOrEmpty(nick) && contact.setPresenceName(nick)) {
            getManager(RosterManager.class).writeToDatabaseAsync();
            this.service.getAvatarService().clear(contact);
        }
        if (contact.getOption(Contact.Options.PREEMPTIVE_GRANT)) {
            subscribed(contact.getAddress().asBareJid());
        } else {
            contact.setOption(Contact.Options.PENDING_SUBSCRIPTION_REQUEST);
            storeContactInvite(from.asBareJid(), Strings.emptyToNull(statusMessage));
        }
        this.service.updateRosterUi();
    }

    private void storeContactInvite(final Jid from, final String reason) {
        final var account = getAccount();
        final var db = this.service.databaseBackend;
        final var open = db.findOpenContactInvite(account, from);
        final RoomInvite row;
        if (open != null) {
            open.received(from, reason, null, false);
            db.updateInvite(open);
            row = open;
        } else {
            row = RoomInvite.contact(account.getUuid(), from, reason);
            db.insertInvite(row);
        }
        BisatLog.d(
                "contact_invite_stored",
                "account",
                account.getJid().asBareJid(),
                "from",
                from,
                "new",
                open == null);
        final boolean stranger =
                !getManager(RosterManager.class).getContact(from).showInContactList();
        if (open == null
                && (!stranger || new AppSettings(context).isNotificationsFromStrangers())) {
            this.service.getNotificationService().notifyInvite(row);
        }
    }

    public void allowInvite(final RoomInvite shown) {
        connection.post(() -> allowOpenInvite(shown));
    }

    public void denyInvite(final RoomInvite shown) {
        connection.post(() -> denyOpenInvite(shown));
    }

    public void blockInvite(final RoomInvite shown) {
        connection.post(() -> blockOpenInvite(shown));
    }

    public void inviteAction(final String uuid, final String action) {
        connection.post(
                () -> {
                    final var invite = this.service.databaseBackend.findInvite(uuid);
                    if (invite == null
                            || !getAccount().getUuid().equals(invite.getAccount())
                            || !RoomInvite.KIND_CONTACT.equals(invite.getKind())) {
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
                    if (XmppConnectionService.ACTION_ALLOW_INVITE.equals(action)) {
                        allowOpenInvite(invite);
                    } else if (XmppConnectionService.ACTION_DENY_INVITE.equals(action)) {
                        denyOpenInvite(invite);
                    } else if (XmppConnectionService.ACTION_BLOCK_INVITE.equals(action)) {
                        blockOpenInvite(invite);
                    }
                });
    }


    private void allowOpenInvite(final RoomInvite shown) {
        final var invite = openContactRow(shown, "allow");
        if (invite == null) {
            return;
        }
        final var jid = invite.getInviter().asBareJid();
        final var contact = getManager(RosterManager.class).getContact(jid);
        contact.resetOption(Contact.Options.PENDING_SUBSCRIPTION_REQUEST);
        subscribed(jid);
        final boolean askBack =
                !contact.getOption(Contact.Options.TO) && !contact.getOption(Contact.Options.ASKING);
        if (askBack) {
            subscribe(jid);
        }
        closeContactInvite(invite, RoomInvite.STATE_JOINED);
        BisatLog.d(
                "contact_invite_allow",
                "account",
                getAccount().getJid().asBareJid(),
                "from",
                jid,
                "ask_back",
                askBack);
    }

    private void denyOpenInvite(final RoomInvite shown) {
        final var invite = openContactRow(shown, "deny");
        if (invite == null) {
            return;
        }
        final var jid = invite.getInviter().asBareJid();
        getManager(RosterManager.class)
                .getContact(jid)
                .resetOption(Contact.Options.PENDING_SUBSCRIPTION_REQUEST);
        unsubscribed(jid);
        closeContactInvite(invite, RoomInvite.STATE_REJECTED);
        BisatLog.d("contact_invite_deny", "account", getAccount().getJid().asBareJid(), "from", jid);
    }

    private void blockOpenInvite(final RoomInvite shown) {
        final var invite = openContactRow(shown, "block");
        if (invite == null) {
            return;
        }
        final var account = getAccount();
        final var jid = invite.getInviter().asBareJid();
        getManager(RosterManager.class)
                .getContact(jid)
                .resetOption(Contact.Options.PENDING_SUBSCRIPTION_REQUEST);
        getManager(BlockingManager.class).block(new RawBlockable(account, jid), false, null);
        closeContactInvite(invite, RoomInvite.STATE_BLOCKED);
        BisatLog.d("contact_invite_block", "account", account.getJid().asBareJid(), "from", jid);
    }

    private RoomInvite openContactRow(final RoomInvite shown, final String action) {
        final var row = this.service.databaseBackend.findInvite(shown.getUuid());
        if (row == null || !RoomInvite.STATE_OPEN.equals(row.getState())) {
            BisatLog.d(
                    "contact_invite_not_open",
                    "account",
                    getAccount().getJid().asBareJid(),
                    "from",
                    shown.getInviter(),
                    "action",
                    action,
                    "state",
                    row == null ? null : row.getState());
            return null;
        }
        return row;
    }

    public void closeAnsweredInvite(final Jid from, final String state, final String by) {
        connection.post(
                () -> {
                    final var account = getAccount();
                    final var open =
                            this.service.databaseBackend.findOpenContactInvite(
                                    account, from.asBareJid());
                    if (open == null) {
                        return;
                    }
                    closeContactInvite(open, state);
                    BisatLog.d(
                            "contact_invite_closed",
                            "account",
                            account.getJid().asBareJid(),
                            "from",
                            from.asBareJid(),
                            "state",
                            state,
                            "by",
                            by);
                });
    }

    private void closeContactInvite(final RoomInvite invite, final String state) {
        invite.setState(state);
        this.service.databaseBackend.updateInvite(invite);
        this.service.getNotificationService().cancelInvite(invite);
        this.service.updateRosterUi();
        this.service.updateConversationUi();
    }

    public void clear() {
        synchronized (this.presences) {
            this.presences.clear();
        }
    }

    public List<Presence> getPresences(final Jid address) {
        synchronized (this.presences) {
            return ImmutableList.copyOf(this.presences.get(address));
        }
    }

    public void subscribe(final Jid address) {
        final String nick = Strings.nullToEmpty(getAccount().getDisplayName());
        connection.call("Subscribe", glue -> glue.subscribe(address.toString(), nick), null);
    }

    public void unsubscribe(final Jid address) {
        connection.call("Unsubscribe", glue -> glue.unsubscribe(address.toString()), null);
    }

    public void unsubscribed(final Jid address) {
        connection.call(
                "DenySubscription", glue -> glue.denySubscription(address.toString()), null);
        closeAnsweredInvite(address, RoomInvite.STATE_REJECTED, "deny");
    }

    public void subscribed(final Jid address) {
        connection.call(
                "ApproveSubscription", glue -> glue.approveSubscription(address.toString()), null);
    }

    public void available() {
        final var account = this.getAccount();
        final Presence.Availability availability;
        if (!account.isShareAvailabilityOn()) {
            availability = Presence.Availability.ONLINE;
        } else if (appSettings.isUserManagedAvailability()) {
            availability = account.getPresenceStatus();
        } else {
            availability = getTargetPresence();
        }
        final String show = Strings.nullToEmpty(availability.toShowString());
        final String status = Strings.nullToEmpty(account.getPresenceStatusMessage());
        connection.call("SetPresence", glue -> glue.setPresence(show, status), null);
    }

    public void idle() {
        final long since =
                getAccount().isIdleOn() && service.checkListeners()
                        ? service.getLastActivity()
                        : 0;
        connection.call("SetIdleSince", glue -> glue.setIdleSince(since), null);
    }

    public void available(final Jid to, final Extension... extensions) {
        available(to, null, extensions);
    }

    public void available(final Jid to, final String message, final Extension... extensions) {
        final var presence = new Presence();
        presence.setTo(to);
        presence.setStatus(message);
        for (final var extension : extensions) {
            presence.addExtension(extension);
        }
        connection.sendPresencePacket(presence);
    }

    private Presence.Availability getTargetPresence() {
        final var device = new Device(context);
        if (appSettings.isDndSyncSystem()
                && device.isPhoneSilenced(appSettings.isDndIncludeSilentMode())) {
            return Presence.Availability.DND;
        } else if (appSettings.isAwayWhenScreenLocked() && device.isScreenLocked()) {
            return Presence.Availability.AWAY;
        } else {
            return Presence.Availability.ONLINE;
        }
    }

    private static void remove(final Multimap<Jid, Presence> map, final Jid address) {
        final var existing = map.get(address.asBareJid());
        final var existingWithAddressRemoved =
                ImmutableList.copyOf(
                        Collections2.filter(existing, p -> !address.equals(p.getFrom())));
        map.replaceValues(address.asBareJid(), existingWithAddressRemoved);
    }
}
