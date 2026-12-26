package com.siproxygo.ui.activity;

import android.app.Notification;
import android.os.Bundle;

import androidx.databinding.DataBindingUtil;
import androidx.preference.PreferenceFragmentCompat;

import com.google.common.collect.ImmutableSet;

import com.siproxygo.R;
import com.siproxygo.databinding.ActivitySettingsBinding;
import com.siproxygo.ui.Activities;
import com.siproxygo.ui.XmppActivity;
import com.siproxygo.ui.fragment.settings.MainSettingsFragment;
import com.siproxygo.ui.fragment.settings.NotificationsSettingsFragment;
import com.siproxygo.ui.fragment.settings.XmppPreferenceFragment;

import java.util.Collections;

public class SettingsActivity extends XmppActivity {

    @Override
    protected void refreshUiReal() {}

    @Override
    protected void onBackendConnected() {
        final var fragmentManager = getSupportFragmentManager();
        final var currentFragment = fragmentManager.findFragmentById(R.id.fragment_container);
        if (currentFragment instanceof XmppPreferenceFragment xmppPreferenceFragment) {
            xmppPreferenceFragment.onBackendConnected();
        }
    }

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final ActivitySettingsBinding binding =
                DataBindingUtil.setContentView(this, R.layout.activity_settings);
        setSupportActionBar(binding.materialToolbar);
        Activities.setStatusAndNavigationBarColors(this, binding.getRoot());

        final var intent = getIntent();
        final var categories = intent == null ? Collections.emptySet() : intent.getCategories();
        final PreferenceFragmentCompat preferenceFragment;
        if (ImmutableSet.of(Notification.INTENT_CATEGORY_NOTIFICATION_PREFERENCES)
                .equals(categories)) {
            preferenceFragment = new NotificationsSettingsFragment();
        } else {
            preferenceFragment = new MainSettingsFragment();
        }

        final var fragmentManager = getSupportFragmentManager();
        final var currentFragment = fragmentManager.findFragmentById(R.id.fragment_container);
        if (currentFragment == null) {
            fragmentManager
                    .beginTransaction()
                    .replace(R.id.fragment_container, preferenceFragment)
                    .commit();
        }
        binding.materialToolbar.setNavigationOnClickListener(
                view -> {
                    if (fragmentManager.getBackStackEntryCount() == 0) {
                        finish();
                    } else {
                        fragmentManager.popBackStack();
                    }
                });
    }
}
