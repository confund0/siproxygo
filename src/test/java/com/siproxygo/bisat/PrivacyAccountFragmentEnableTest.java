package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.siproxygo.ui.AccountActivity;
import com.siproxygo.ui.AccountDraft;
import com.siproxygo.ui.AccountDraft.Field;
import com.siproxygo.ui.AccountDraft.Key;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class PrivacyAccountFragmentEnableTest {

    private Field save(final Rig rig, final AccountDraft draft) {
        try {
            return AccountActivity.save(rig.service, rig.account, draft);
        } catch (final IllegalStateException e) {
            assertEquals("Application is not Conversations", e.getMessage());
            return Field.NONE;
        }
    }

    @Test
    public void receiptsOffSetsAccountAndSaves() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        final AccountDraft draft = new AccountDraft(rig.account);
        draft.set(Key.RECEIPTS, false);
        save(rig, draft);
        assertFalse(rig.account.isReceiptsOn());
        final var config =
                new JSONObject(BisatConfig.json(rig.app, rig.service.databaseBackend, rig.saved()));
        assertFalse(config.getJSONObject("features").getBoolean("receipts"));
    }

    @Test
    public void chatStatesOffSetsAccountAndSaves() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        final AccountDraft draft = new AccountDraft(rig.account);
        draft.set(Key.CHAT_STATES, false);
        save(rig, draft);
        assertFalse(rig.account.isChatStatesOn());
        assertFalse(rig.saved().isChatStatesOn());
    }

    @Test
    public void idleOnSetsAccountAndSaves() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        final AccountDraft draft = new AccountDraft(rig.account);
        draft.set(Key.IDLE, true);
        save(rig, draft);
        assertTrue(rig.account.isIdleOn());
        assertTrue(rig.saved().isIdleOn());
    }

    @Test
    public void shareAvailabilityOffSetsAccountAndSaves() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        final AccountDraft draft = new AccountDraft(rig.account);
        draft.set(Key.SHARE_AVAILABILITY, false);
        save(rig, draft);
        assertFalse(rig.account.isShareAvailabilityOn());
        assertFalse(rig.saved().isShareAvailabilityOn());
    }
}
