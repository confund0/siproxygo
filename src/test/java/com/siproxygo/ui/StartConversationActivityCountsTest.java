package com.siproxygo.ui;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import com.siproxygo.android.model.Bookmark;
import com.siproxygo.android.model.ImmutableBookmark;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Contact;
import com.siproxygo.entities.Conversation;
import com.siproxygo.persistance.DatabaseBackend;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.ui.util.ChatListFilter;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class StartConversationActivityCountsTest {

    private static Account wiredAccount() {
        final Application app = RuntimeEnvironment.getApplication();
        final XmppConnectionService service =
                Robolectric.buildService(XmppConnectionService.class).get();
        service.databaseBackend = DatabaseBackend.getInstance(app);
        final Account account = new Account(Jid.of("self@example.com"), "secret");
        final XmppConnection connection = new XmppConnection(account, service);
        account.setXmppConnection(connection);
        return account;
    }

    private static Contact contact(final Account account, final String local) {
        final Contact contact = new Contact(Jid.of(local + "@example.com"));
        contact.setAccount(account);
        contact.setOption(Contact.Options.IN_ROSTER);
        return contact;
    }

    @Test
    public void contactsOf_hiddenOfflineContactNotCounted() {
        final Account account = wiredAccount();
        final Contact offline = contact(account, "alice");
        assertEquals(List.of(), StartConversationActivity.contactsOf(List.of(offline), false));
        assertEquals(List.of(offline), StartConversationActivity.contactsOf(List.of(offline), true));
    }

    @Test
    public void contactsOf_keepsOnlyRosterContacts() {
        final Account account = wiredAccount();
        final Contact inRoster = contact(account, "alice");
        final Contact notInRoster = new Contact(Jid.of("bob@example.com"));
        notInRoster.setAccount(account);
        assertEquals(
                List.of(inRoster),
                StartConversationActivity.contactsOf(List.of(inRoster, notInRoster), true));
    }

    private static Bookmark bookmark(final Account account, final String room) {
        return ImmutableBookmark.builder()
                .account(account)
                .address(Jid.of(room + "@conference.example.com"))
                .isAutoJoin(false)
                .groups(List.of())
                .build();
    }

    @Test
    public void bookmarksOf_neverJoinedBookmarkCountsAsChannel() {
        final Account account = wiredAccount();
        final Bookmark bookmark = bookmark(account, "room");
        final var channels =
                StartConversationActivity.bookmarksOf(
                        List.of(bookmark), ChatListFilter.CHANNELS, b -> null);
        final var groups =
                StartConversationActivity.bookmarksOf(
                        List.of(bookmark), ChatListFilter.GROUPS, b -> null);
        assertEquals(List.of(bookmark), channels);
        assertEquals(List.of(), groups);
    }

    @Test
    public void bookmarksOf_joinedPrivateRoomCountsAsGroup() {
        final Account account = wiredAccount();
        final Bookmark bookmark = bookmark(account, "room");
        final Conversation group =
                new Conversation(
                        "room", account, bookmark.getAddress(), Conversation.MODE_MULTI) {
                    @Override
                    public boolean isPrivateAndNonAnonymous() {
                        return true;
                    }
                };
        final var groups =
                StartConversationActivity.bookmarksOf(
                        List.of(bookmark), ChatListFilter.GROUPS, b -> group);
        assertEquals(List.of(bookmark), groups);
    }
}
