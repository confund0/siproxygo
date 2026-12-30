package com.siproxygo.ui;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import com.siproxygo.R;
import com.siproxygo.bisat.GlueError;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class NewChatDialogTest {

    private final Context context = RuntimeEnvironment.getApplication();

    @Test
    public void knownCodesGetOurText() {
        assertEquals(text(R.string.invalid_jid), describe("invalidArgument", "x", ""));
        assertEquals(text(R.string.new_chat_timeout), describe("timeout", "x", ""));
        assertEquals(text(R.string.new_chat_not_reachable), describe("notReachable", "x", ""));
        assertEquals(text(R.string.not_connected_try_again), describe("notConnected", "x", ""));
        assertEquals(text(R.string.new_chat_no_invite_link), describe("noInviteLink", "x", ""));
        assertEquals(
                text(R.string.account_status_proxy_unavailable), describe("proxy", "x", ""));
    }

    @Test
    public void hostLeavesTheTokenOut() {
        assertEquals(
                "invite.example.com",
                NewChatDialog.host("https://invite.example.com/register?t=SECRET"));
    }

    @Test
    public void otherCodesGetBisatTextThenServerText() {
        assertEquals("bisat says", describe("stanza", "bisat says", "server says"));
        assertEquals("server says", describe("stanza", "", "server says"));
        final var raw = new GlueError("stanza", "", 0, "", "", "", 0);
        assertEquals(raw.toString(), NewChatDialog.describe(context, raw));
    }

    private String describe(final String code, final String text, final String serverText) {
        return NewChatDialog.describe(context, new GlueError(code, "", 0, text, "", serverText, 0));
    }

    private String text(final int id) {
        return context.getString(id);
    }
}
