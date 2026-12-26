package com.siproxygo.ui.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import com.siproxygo.R;
import com.siproxygo.entities.Account;
import com.siproxygo.ui.ConversationsActivity;
import com.siproxygo.ui.XmppActivity;
import com.siproxygo.xmpp.Jid;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AccountChoiceTest {

    private static Account account(final String jid) {
        return new Account(Jid.of(jid), "pw");
    }

    private static XmppActivity activity() {
        return Robolectric.buildActivity(ConversationsActivity.class).create().get();
    }

    private static View row() {
        final var context =
                new ContextThemeWrapper(
                        RuntimeEnvironment.getApplication(), R.style.Theme_Conversations3);
        return LayoutInflater.from(context).inflate(R.layout.account_choice_row, null, false);
    }

    @Test
    public void oneAccountHidesRow() {
        final Account alice = account("alice@example.org");
        final View row = row();
        final AccountChoice choice = AccountChoice.bind(activity(), row, List.of(alice), null);
        assertEquals(View.GONE, row.getVisibility());
        assertSame(alice, choice.get());
    }

    @Test
    public void twoAccountsWithNoInitialShowRowUnpicked() {
        final Account alice = account("alice@example.org");
        final Account bob = account("bob@example.org");
        final View row = row();
        final AccountChoice choice =
                AccountChoice.bind(activity(), row, List.of(alice, bob), null);
        assertEquals(View.VISIBLE, row.getVisibility());
        assertNull(choice.get());
    }

    @Test
    public void twoAccountsWithGivenInitialPicksThatOne() {
        final Account alice = account("alice@example.org");
        final Account bob = account("bob@example.org");
        final View row = row();
        final AccountChoice choice =
                AccountChoice.bind(activity(), row, List.of(alice, bob), bob);
        assertEquals(View.VISIBLE, row.getVisibility());
        assertSame(bob, choice.get());
    }
}
