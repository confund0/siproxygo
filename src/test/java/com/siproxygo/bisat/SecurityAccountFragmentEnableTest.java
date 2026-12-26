package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import com.siproxygo.ui.AccountActivity;
import com.siproxygo.ui.AccountDraft;
import com.siproxygo.ui.AccountDraft.Field;
import com.siproxygo.ui.AccountDraft.Key;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class SecurityAccountFragmentEnableTest {

    private Field save(final Rig rig, final AccountDraft draft) {
        try {
            return AccountActivity.save(rig.service, rig.account, draft);
        } catch (final IllegalStateException e) {
            assertEquals("Application is not Conversations", e.getMessage());
            return Field.NONE;
        }
    }

    @Test
    public void btbvOffSetsAccountAndSaves() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        final AccountDraft draft = new AccountDraft(rig.account);
        draft.set(Key.BTBV, false);
        save(rig, draft);
        assertFalse(rig.account.isBtbvOn());
        assertFalse(rig.saved().isBtbvOn());
    }
}
