package com.siproxygo.xmpp.manager;

import android.util.Log;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import com.google.common.base.Strings;
import com.google.common.collect.Collections2;
import com.google.common.collect.ImmutableList;
import com.siproxygo.Config;
import com.siproxygo.android.AbstractPhoneContact;
import com.siproxygo.entities.Contact;
import com.siproxygo.entities.Roster;
import com.siproxygo.entities.RoomInvite;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.utils.ReplacingSerialSingleThreadExecutor;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;

public class RosterManager extends AbstractManager implements Roster {

    public record Entry(
            Jid jid, String name, Collection<String> groups, String subscription, boolean ask) {}

    private final ReplacingSerialSingleThreadExecutor dbExecutor =
            new ReplacingSerialSingleThreadExecutor(RosterManager.class.getName());

    private final Map<Jid, Contact> contacts = new HashMap<>();

    private final XmppConnectionService service;

    public RosterManager(final XmppConnectionService service, final XmppConnection connection) {
        super(service, connection);
        this.service = service;
    }

    public void setRosterItems(final Collection<Entry> items) {
        final List<Contact> changed = new ArrayList<>();
        final Map<Jid, String> answered = new HashMap<>();
        synchronized (this.contacts) {
            markAllAsNotInRoster();
            for (final var item : items) {
                changed.add(processRosterItem(item, false, answered));
            }
        }
        for (final Contact contact : changed) {
            service.getAvatarService().clear(contact);
        }
        this.triggerUiUpdates();
        this.writeToDatabaseAsync();
        closeAnsweredInvites(answered);
    }

    public void modifyRosterItem(final Entry item, final boolean removed) {
        final Contact contact;
        final Map<Jid, String> answered = new HashMap<>();
        synchronized (this.contacts) {
            contact = processRosterItem(item, removed, answered);
        }
        service.getAvatarService().clear(contact);
        this.triggerUiUpdates();
        this.writeToDatabaseAsync();
        closeAnsweredInvites(answered);
    }

    private void closeAnsweredInvites(final Map<Jid, String> answered) {
        final var presences = getManager(PresenceManager.class);
        for (final var entry : answered.entrySet()) {
            presences.closeAnsweredInvite(entry.getKey(), entry.getValue(), "roster");
        }
    }

    private void triggerUiUpdates() {
        this.service.updateConversationUi();
        this.service.updateRosterUi();
        this.service.getShortcutService().refresh();
    }

    private Contact processRosterItem(
            final Entry item, final boolean removed, final Map<Jid, String> answered) {
        final Jid jid = item.jid();
        final var contact = getContactInternal(jid);
        boolean bothPre =
                contact.getOption(Contact.Options.TO) && contact.getOption(Contact.Options.FROM);
        final boolean fromPre = contact.getOption(Contact.Options.FROM);
        if (!contact.getOption(Contact.Options.DIRTY_PUSH)) {
            contact.setServerName(item.name());
            contact.setGroups(item.groups());
        }
        if (removed) {
            contact.resetOption(Contact.Options.IN_ROSTER);
            contact.resetOption(Contact.Options.DIRTY_DELETE);
            contact.resetOption(Contact.Options.PREEMPTIVE_GRANT);
        } else {
            contact.setOption(Contact.Options.IN_ROSTER);
            contact.resetOption(Contact.Options.DIRTY_PUSH);
            contact.setSubscription(item.subscription(), item.ask());
        }
        if (removed) {
            answered.put(jid.asBareJid(), RoomInvite.STATE_REJECTED);
        } else if (!fromPre && contact.getOption(Contact.Options.FROM)) {
            answered.put(jid.asBareJid(), RoomInvite.STATE_JOINED);
        }
        boolean both =
                contact.getOption(Contact.Options.TO) && contact.getOption(Contact.Options.FROM);
        if ((both != bothPre) && both) {
            final var account = getAccount();
            Log.d(
                    Config.LOGTAG,
                    account.getJid().asBareJid()
                            + ": gained mutual presence subscription with "
                            + contact.getAddress());
            final var axolotlService = account.getAxolotlService();
            if (axolotlService != null) {
                axolotlService.clearErrorsInFetchStatusMap(contact.getAddress());
            }
        }
        return contact;
    }

    @Override
    @NonNull
    public Contact getContact(@NonNull final Jid jid) {
        synchronized (this.contacts) {
            return this.getContactInternal(jid);
        }
    }

    @NonNull
    public Contact getContactInternal(@NonNull final Jid jid) {
        final var existing = this.contacts.get(jid.asBareJid());
        if (existing != null) {
            return existing;
        }
        final var contact = new Contact(jid.asBareJid());
        contact.setAccount(getAccount());
        this.contacts.put(jid.asBareJid(), contact);
        return contact;
    }

    @Override
    @Nullable
    public Contact getContactFromContactList(@NonNull final Jid jid) {
        synchronized (this.contacts) {
            final var contact = this.contacts.get(jid.asBareJid());
            if (contact != null && contact.showInContactList()) {
                return contact;
            } else {
                return null;
            }
        }
    }

    @Override
    public List<Contact> getContacts() {
        synchronized (this.contacts) {
            return ImmutableList.copyOf(this.contacts.values());
        }
    }

    @Override
    public ImmutableList<Contact> getWithSystemAccounts(
            final Class<? extends AbstractPhoneContact> clazz) {
        final int option = Contact.getOption(clazz);
        synchronized (this.contacts) {
            return ImmutableList.copyOf(
                    Collections2.filter(this.contacts.values(), c -> c.getOption(option)));
        }
    }

    private void markAllAsNotInRoster() {
        for (final var contact : this.contacts.values()) {
            contact.resetOption(Contact.Options.IN_ROSTER);
        }
    }

    public void restore() {
        synchronized (this.contacts) {
            this.contacts.clear();
            this.contacts.putAll(getDatabase().readRoster(getAccount()));
        }
    }

    public void writeToDatabaseAsync() {
        this.dbExecutor.execute(this::writeToDatabase);
    }

    public void writeToDatabase() {
        final var account = getAccount();
        final List<Contact> contacts;
        synchronized (this.contacts) {
            contacts = ImmutableList.copyOf(this.contacts.values());
        }
        getDatabase().writeRoster(account, contacts);
    }

    public void syncDirtyContacts() {
        synchronized (this.contacts) {
            for (final var contact : this.contacts.values()) {
                if (contact.getOption(Contact.Options.DIRTY_PUSH)) {
                    addRosterItem(contact, null);
                }
                if (contact.getOption(Contact.Options.DIRTY_DELETE)) {
                    deleteRosterItem(contact);
                }
            }
        }
    }

    public void addRosterItem(final Contact contact, final String preAuth) {
        final var address = contact.getAddress().asBareJid();
        contact.resetOption(Contact.Options.DIRTY_DELETE);
        contact.setOption(Contact.Options.DIRTY_PUSH);
        this.writeToDatabaseAsync();
        final boolean ask = contact.getOption(Contact.Options.ASKING);
        final boolean sendUpdates =
                contact.getOption(Contact.Options.PENDING_SUBSCRIPTION_REQUEST)
                        && contact.getOption(Contact.Options.PREEMPTIVE_GRANT);
        final String name = Strings.nullToEmpty(contact.getServerName());
        final String groups = new JSONArray(contact.getGroups()).toString();
        connection.call(
                "SetRosterItem", glue -> glue.setRosterItem(address.toString(), name, groups), null);
        if (sendUpdates) {
            getManager(PresenceManager.class).subscribed(contact.getAddress().asBareJid());
        }
        if (ask) {
            getManager(PresenceManager.class).subscribe(contact.getAddress().asBareJid());
        }
    }

    public void deleteRosterItem(final Contact contact) {
        final var address = contact.getAddress().asBareJid();
        contact.resetOption(Contact.Options.PREEMPTIVE_GRANT);
        contact.resetOption(Contact.Options.DIRTY_PUSH);
        contact.setOption(Contact.Options.DIRTY_DELETE);
        this.writeToDatabaseAsync();
        connection.call(
                "RemoveRosterItem", glue -> glue.removeRosterItem(address.toString()), null);
    }
}
