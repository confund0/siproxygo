package com.siproxygo.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.ComponentName;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import androidx.viewpager2.widget.ViewPager2;
import com.siproxygo.R;
import com.siproxygo.services.XmppConnectionService;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ConferenceDetailsActivityTest {

    @Test
    public void tabsLayOut() {
        shadowOf(RuntimeEnvironment.getApplication())
                .declareComponentUnbindable(
                        new ComponentName(
                                RuntimeEnvironment.getApplication(), XmppConnectionService.class));
        final Intent intent =
                new Intent(RuntimeEnvironment.getApplication(), ConferenceDetailsActivity.class)
                        .setAction(ConferenceDetailsActivity.ACTION_VIEW_MUC)
                        .putExtra("uuid", "no-such-room");
        final ConferenceDetailsActivity activity =
                Robolectric.buildActivity(ConferenceDetailsActivity.class, intent).setup().get();
        shadowOf(Looper.getMainLooper()).idle();
        final ViewPager2 pager = activity.findViewById(R.id.view_pager);
        assertEquals(4, pager.getAdapter().getItemCount());
        assertTrue(
                activity.getSupportFragmentManager().getFragments().stream()
                        .anyMatch(f -> f instanceof RoomBasicFragment && f.getView() != null));
        pager.setCurrentItem(1, false);
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(
                activity.getSupportFragmentManager().getFragments().stream()
                        .anyMatch(f -> f instanceof RoomParticipantsFragment && f.getView() != null));
        pager.setCurrentItem(2, false);
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(
                activity.getSupportFragmentManager().getFragments().stream()
                        .anyMatch(f -> f instanceof MediaGalleryFragment && f.getView() != null));
        assertEquals(View.GONE, activity.findViewById(R.id.save_bar).getVisibility());
        pager.setCurrentItem(3, false);
        shadowOf(Looper.getMainLooper()).idle();
        assertTrue(
                activity.getSupportFragmentManager().getFragments().stream()
                        .anyMatch(f -> f instanceof RoomConfigFragment && f.getView() != null));
        assertEquals(View.VISIBLE, activity.findViewById(R.id.save_bar).getVisibility());
    }
}
