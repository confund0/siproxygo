package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.google.common.util.concurrent.ListenableFuture;
import com.siproxygo.R;
import com.siproxygo.entities.Account;
import com.siproxygo.ui.util.ChangePasswordDialog;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ChangePasswordTest {

    private static final String NEW_PASSWORD = "pw-New-0815";
    private static final String LOG_LINE =
            "event=password_change account=alice@example.org result=";

    private Rig rig;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
    }

    private ListenableFuture<Void> change(final String tail) throws Exception {
        final int from = rig.glue().calls.size();
        final var future = rig.service.updateAccountPasswordOnServer(rig.account, NEW_PASSWORD);
        rig.drain();
        assertEquals(List.of("changePassword " + NEW_PASSWORD), rig.callsAfter(from));
        rig.emit("result", "{\"id\":\"req-" + from + "\",\"op\":\"ChangePassword\"" + tail + "}");
        return future;
    }

    private int failureText(final String code, final String condition) throws Exception {
        final var future =
                change(
                        ",\"error\":{\"code\":\""
                                + code
                                + "\",\"condition\":\""
                                + condition
                                + "\",\"text\":\"no\"}");
        final var e =
                assertThrows(ExecutionException.class, () -> future.get(5, TimeUnit.SECONDS));
        assertEquals(Rig.PASSWORD, rig.account.getPassword());
        assertEquals(Rig.PASSWORD, rig.saved().getPassword());
        return ChangePasswordDialog.errorText(e.getCause());
    }

    @Test
    public void successStoresThePassword() throws Exception {
        rig.account.setOption(Account.OPTION_MAGIC_CREATE, true);
        rig.service.databaseBackend.updateAccount(rig.account);
        change("").get(5, TimeUnit.SECONDS);
        assertEquals(NEW_PASSWORD, rig.account.getPassword());
        assertEquals(NEW_PASSWORD, rig.saved().getPassword());
        assertFalse(rig.saved().isOptionSet(Account.OPTION_MAGIC_CREATE));
        final String log = Rig.log();
        assertTrue(log, log.contains(LOG_LINE + "ok"));
        assertFalse(log.contains(NEW_PASSWORD));
    }

    @Test
    public void weakPasswordShowsItsText() throws Exception {
        assertEquals(R.string.password_too_weak, failureText("weakPassword", ""));
        final String log = Rig.log();
        assertTrue(log, log.contains(LOG_LINE + "weakPassword"));
    }

    @Test
    public void rateLimitedShowsItsText() throws Exception {
        assertEquals(R.string.too_many_attempts, failureText("rateLimited", ""));
    }

    @Test
    public void notAllowedShowsTheGeneralText() throws Exception {
        assertEquals(R.string.could_not_change_password, failureText("stanza", "not-allowed"));
    }
}
