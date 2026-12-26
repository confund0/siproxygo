package com.siproxygo.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import android.content.Context;
import android.content.Intent;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class NewChatIntentTest {

    private final Context context = RuntimeEnvironment.getApplication();

    @Test
    public void linkIntentCarriesTheRawTextAndTheAccount() {
        final Intent intent =
                ConversationsActivity.newChatIntent(
                        context, "xmpp:romeo@example.com?message", "juliet@example.net");
        assertEquals(
                ConversationsActivity.class.getName(), intent.getComponent().getClassName());
        final var input = ConversationsActivity.newChatInput(intent);
        assertEquals("xmpp:romeo@example.com?message", input.text());
        assertEquals("juliet@example.net", input.account());
        assertFalse(input.scanned());
    }

    @Test
    public void linkWithoutAccountHasNone() {
        final var input =
                ConversationsActivity.newChatInput(
                        ConversationsActivity.newChatIntent(context, "romeo@example.com", null));
        assertEquals("romeo@example.com", input.text());
        assertNull(input.account());
    }

    @Test
    public void noLinkGivesNoInput() {
        assertNull(ConversationsActivity.newChatInput(null));
        assertNull(ConversationsActivity.newChatInput(new Intent()));
        assertNull(
                ConversationsActivity.newChatInput(
                        ConversationsActivity.newChatIntent(context, "", "juliet@example.net")));
    }

    @Test
    public void linkFromTheRecentsListIsNotRunAgain() {
        final Intent intent =
                ConversationsActivity.newChatIntent(context, "romeo@example.com", null);
        intent.addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY);
        assertNull(ConversationsActivity.newChatInput(intent));
    }
}
