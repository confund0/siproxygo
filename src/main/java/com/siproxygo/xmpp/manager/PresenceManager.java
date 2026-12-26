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
import com.siproxygo.entities.Contact;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Message;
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
            final Conversation conversation =
                    this.service.findOrCreateConversation(
                            account, contact.getAddress().asBareJid(), false, false);
            if (!Strings.isNullOrEmpty(statusMessage) && conversation.countMessages() == 0) {
                conversation.add(
                        new Message(
                                conversation,
                                statusMessage,
                                Message.ENCRYPTION_NONE,
                                Message.STATUS_RECEIVED));
            }
        }
        this.service.updateRosterUi();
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
