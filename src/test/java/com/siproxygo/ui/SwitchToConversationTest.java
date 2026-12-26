package com.siproxygo.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Intent;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.Conversational;
import com.siproxygo.xmpp.Jid;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class SwitchToConversationTest {

    private static Conversation conversation() {
        final Account account = new Account(Jid.of("juliet@example.net"), "pw");
        return new Conversation(
                "romeo", account, Jid.of("romeo@example.com"), Conversational.MODE_SINGLE);
    }

    @Test
    public void conversationsActivityStaysOpen() {
        final ConversationsActivity activity =
                Robolectric.buildActivity(ConversationsActivity.class).get();
        final Conversation conversation = conversation();
        activity.switchToConversationDoNotAppend(conversation, "Hi");
        assertFalse(activity.isFinishing());
        final Intent started = shadowOf(activity).getNextStartedActivity();
        assertEquals(
                conversation.getUuid(),
                started.getStringExtra(ConversationsActivity.EXTRA_CONVERSATION));
        assertEquals("Hi", started.getStringExtra(Intent.EXTRA_TEXT));
    }

    @Test
    public void otherActivityFinishes() {
        final StartConversationActivity activity =
                Robolectric.buildActivity(StartConversationActivity.class).get();
        activity.switchToConversationDoNotAppend(conversation(), null);
        assertTrue(activity.isFinishing());
    }
}
