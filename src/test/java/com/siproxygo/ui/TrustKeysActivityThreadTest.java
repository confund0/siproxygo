package com.siproxygo.ui;

import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.ComponentName;
import android.os.Looper;
import com.siproxygo.services.XmppConnectionService;
import java.lang.reflect.Field;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class TrustKeysActivityThreadTest {

    @Test
    public void onKeyStatusUpdatedRunsOnUiThread() throws Exception {
        shadowOf(RuntimeEnvironment.getApplication())
                .declareComponentUnbindable(
                        new ComponentName(
                                RuntimeEnvironment.getApplication(), XmppConnectionService.class));
        final TrustKeysActivity activity =
                Robolectric.buildActivity(TrustKeysActivity.class).setup().get();

        final Field field = TrustKeysActivity.class.getDeclaredField("ownKeysToTrust");
        field.setAccessible(true);
        @SuppressWarnings("unchecked")
        final Map<String, Boolean> ownKeysToTrust = (Map<String, Boolean>) field.get(activity);
        ownKeysToTrust.put("sentinel", false);

        final Thread thread = new Thread(() -> activity.onKeyStatusUpdated(null));
        thread.start();
        thread.join();

        assertTrue(
                "onKeyStatusUpdated must not touch ownKeysToTrust off the main thread",
                ownKeysToTrust.containsKey("sentinel"));

        shadowOf(Looper.getMainLooper()).idle();

        assertTrue(
                "the posted runOnUiThread body must clear ownKeysToTrust",
                ownKeysToTrust.isEmpty());
    }
}
