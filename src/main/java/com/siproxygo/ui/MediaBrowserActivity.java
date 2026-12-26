package com.siproxygo.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import androidx.databinding.DataBindingUtil;
import com.siproxygo.R;
import com.siproxygo.databinding.ActivityMediaBrowserBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Contact;
import com.siproxygo.xmpp.Jid;

public class MediaBrowserActivity extends XmppActivity {

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final ActivityMediaBrowserBinding binding =
                DataBindingUtil.setContentView(this, R.layout.activity_media_browser);
        Activities.setStatusAndNavigationBarColors(this, binding.getRoot());
        setSupportActionBar(binding.toolbar);
        configureActionBar(getSupportActionBar());
        if (savedInstanceState == null) {
            final String account = getIntent().getStringExtra("account");
            final String jid = getIntent().getStringExtra("jid");
            if (account == null || jid == null) {
                throw new IllegalStateException("Activity started with incomplete extras");
            }
            getSupportFragmentManager()
                    .beginTransaction()
                    .replace(R.id.media_gallery, MediaGalleryFragment.of(account, Jid.of(jid)))
                    .commit();
        }
    }

    private MediaGalleryFragment galleryFragment() {
        return getSupportFragmentManager().findFragmentById(R.id.media_gallery)
                        instanceof MediaGalleryFragment gallery
                ? gallery
                : null;
    }

    @Override
    public boolean onCreateOptionsMenu(final Menu menu) {
        getMenuInflater().inflate(R.menu.activity_media_browser, menu);
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        if (item.getItemId() == R.id.action_filter) {
            final MediaGalleryFragment gallery = galleryFragment();
            if (gallery != null) {
                gallery.showFilterSelection();
            }
            return true;
        } else {
            return super.onOptionsItemSelected(item);
        }
    }

    @Override
    protected void refreshUiReal() {}

    @Override
    protected void onBackendConnected() {
        final MediaGalleryFragment gallery = galleryFragment();
        if (gallery != null) {
            gallery.reload();
        }
    }

    public static void launch(Context context, Contact contact) {
        launch(context, contact.getAccount(), contact.getAddress().asBareJid().toString());
    }

    private static void launch(Context context, Account account, String jid) {
        final Intent intent = new Intent(context, MediaBrowserActivity.class);
        intent.putExtra("account", account.getUuid());
        intent.putExtra("jid", jid);
        context.startActivity(intent);
    }
}
