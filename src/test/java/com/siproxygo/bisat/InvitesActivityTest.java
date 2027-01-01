package com.siproxygo.bisat;

import static android.view.View.MeasureSpec.EXACTLY;
import static android.view.View.MeasureSpec.makeMeasureSpec;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import com.siproxygo.R;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.RoomInvite;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.ui.InvitesActivity;
import com.siproxygo.xmpp.Jid;
import java.lang.reflect.Method;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class InvitesActivityTest {

    private Rig rig;
    private Account second;
    private InvitesActivity activity;

    @Before
    public void setUp() throws Exception {
        rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.online();
        second = rig.addAccount("carol@example.org/SiproxyGo.xyz");
        rig.service.databaseBackend.insertInvite(
                new RoomInvite(
                        second.getUuid(),
                        Jid.of("older@conference.example.org"),
                        Jid.of("dave@example.org/pc"),
                        "",
                        "",
                        true));
        Thread.sleep(5);
        rig.service.databaseBackend.insertInvite(
                new RoomInvite(
                        rig.account.getUuid(),
                        Jid.of("newer@conference.example.org"),
                        Jid.of("bob@example.org/pc"),
                        "come in",
                        "pw",
                        true));
        activity = Robolectric.buildActivity(InvitesActivity.class).create().get();
        activity.xmppConnectionService = rig.service;
        invoke("onBackendConnected");
        waitForLoad();
    }

    private void invoke(final String name) throws Exception {
        final Method method = InvitesActivity.class.getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(activity);
    }

    private void waitForLoad() throws InterruptedException {
        final CountDownLatch latch = new CountDownLatch(1);
        XmppConnectionService.DATABASE_READER.execute(latch::countDown);
        assertTrue(latch.await(10, TimeUnit.SECONDS));
        shadowOf(android.os.Looper.getMainLooper()).idle();
    }

    private android.graphics.Bitmap bitmapOf(final android.graphics.drawable.Drawable drawable) {
        final android.graphics.Bitmap bitmap =
                android.graphics.Bitmap.createBitmap(
                        24, 24, android.graphics.Bitmap.Config.ARGB_8888);
        final android.graphics.Canvas canvas = new android.graphics.Canvas(bitmap);
        drawable.setBounds(0, 0, 24, 24);
        drawable.draw(canvas);
        return bitmap;
    }

    private RecyclerView list() {
        final RecyclerView recyclerView = activity.findViewById(R.id.invites_list);
        recyclerView.measure(makeMeasureSpec(1080, EXACTLY), makeMeasureSpec(1920, EXACTLY));
        recyclerView.layout(0, 0, 1080, 1920);
        shadowOf(android.os.Looper.getMainLooper()).idle();
        return recyclerView;
    }

    @Test
    public void openInvitesShowNewestFirstAndRejectMovesToHistory() throws Exception {
        final RecyclerView recyclerView = list();
        assertEquals(2, recyclerView.getAdapter().getItemCount());
        final View row0 = recyclerView.getChildAt(0);
        final TextView room0 = row0.findViewById(R.id.room);
        assertTrue(room0.getText().toString().contains("newer"));

        final Button reject = row0.findViewById(R.id.reject);
        reject.performClick();
        rig.drain();
        rig.drain();
        invoke("refreshUiReal");
        waitForLoad();

        final RecyclerView afterReject = list();
        assertEquals(1, afterReject.getAdapter().getItemCount());

        final var tabLayout =
                (com.google.android.material.tabs.TabLayout)
                        activity.findViewById(R.id.tab_layout);
        tabLayout.selectTab(tabLayout.getTabAt(1));
        waitForLoad();

        final RecyclerView history = list();
        assertEquals(1, history.getAdapter().getItemCount());
        final View historyRow = history.getChildAt(0);
        final TextView state = historyRow.findViewById(R.id.state);
        assertEquals(View.VISIBLE, state.getVisibility());
        assertTrue(state.getText().toString().startsWith("Rejected · "));
    }

    @Test
    public void roomRowShowsItsLinesAndCheckOpensTheDialog() throws Exception {
        final View row0 = list().getChildAt(0);
        assertEquals(
                "• From: bob@example.org",
                ((TextView) row0.findViewById(R.id.from)).getText().toString());
        assertEquals(
                "• To: alice@example.org",
                ((TextView) row0.findViewById(R.id.account)).getText().toString());
        assertEquals(
                "• Message: come in",
                ((TextView) row0.findViewById(R.id.reason)).getText().toString());
        final Button check = row0.findViewById(R.id.join);
        assertEquals("Check", check.getText().toString());

        check.performClick();
        shadowOf(android.os.Looper.getMainLooper()).idle();
        assertTrue(activity.getSupportFragmentManager().findFragmentByTag("invite_check") != null);
    }

    @Test
    public void contactRowShowsPersonGlyphAndAcceptMovesItToHistoryAccepted() throws Exception {
        rig.service.databaseBackend.insertInvite(
                RoomInvite.contact(rig.account.getUuid(), Jid.of("erin@example.org"), ""));
        invoke("refreshUiReal");
        waitForLoad();

        final RecyclerView recyclerView = list();
        View contactRow = null;
        for (int i = 0; i < recyclerView.getChildCount(); i++) {
            final View row = recyclerView.getChildAt(i);
            final TextView room = row.findViewById(R.id.room);
            if (room.getText().toString().contains("erin")) {
                contactRow = row;
                break;
            }
        }
        assertTrue(contactRow != null);
        final ImageView icon = contactRow.findViewById(R.id.kind_icon);
        final var expected =
                androidx.core.content.ContextCompat.getDrawable(
                        activity, R.drawable.ic_person_24dp);
        assertTrue(bitmapOf(expected).sameAs(bitmapOf(icon.getDrawable())));
        final Button allow = contactRow.findViewById(R.id.join);
        assertEquals("Accept", allow.getText().toString());

        allow.performClick();
        rig.drain();
        rig.drain();
        invoke("refreshUiReal");
        waitForLoad();

        final var tabLayout =
                (com.google.android.material.tabs.TabLayout)
                        activity.findViewById(R.id.tab_layout);
        tabLayout.selectTab(tabLayout.getTabAt(1));
        waitForLoad();
        final RecyclerView history = list();
        View historyRow = null;
        for (int i = 0; i < history.getChildCount(); i++) {
            final View row = history.getChildAt(i);
            final TextView room = row.findViewById(R.id.room);
            if (room.getText().toString().contains("erin")) {
                historyRow = row;
                break;
            }
        }
        assertTrue(historyRow != null);
        final TextView state = historyRow.findViewById(R.id.state);
        assertTrue(state.getText().toString().startsWith("Accepted · "));
    }
}
