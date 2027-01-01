package com.siproxygo.ui;

import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.robolectric.Shadows.shadowOf;

import android.content.ComponentName;
import android.os.Looper;
import com.siproxygo.entities.Account;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import java.lang.reflect.Field;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AccountActivityThreadTest {

    @Test
    public void onAccountUpdateRunsOnUiThread() throws Exception {
        shadowOf(RuntimeEnvironment.getApplication())
                .declareComponentUnbindable(
                        new ComponentName(
                                RuntimeEnvironment.getApplication(), XmppConnectionService.class));
        final AccountActivity activity =
                Robolectric.buildActivity(AccountActivity.class).setup().get();

        final Field field = AccountActivity.class.getDeclaredField("account");
        field.setAccessible(true);
        final Account sentinel = new Account(Jid.of("sentinel@example.org"), "");
        field.set(activity, sentinel);

        final Thread thread = new Thread(activity::onAccountUpdate);
        thread.start();
        thread.join();

        assertSame(
                "onAccountUpdate must not set account off the main thread",
                sentinel,
                field.get(activity));

        shadowOf(Looper.getMainLooper()).idle();

        assertNotSame(
                "the posted runOnUiThread body must update account",
                sentinel,
                field.get(activity));
    }
}
