package com.siproxygo.ui;

import android.annotation.SuppressLint;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;

import androidx.appcompat.app.ActionBar;
import androidx.appcompat.view.menu.MenuBuilder;

public abstract class ActionBarActivity extends BaseActivity {
    public static void configureActionBar(ActionBar actionBar) {
        configureActionBar(actionBar, true);
    }

    public static void configureActionBar(ActionBar actionBar, boolean upNavigation) {
        if (actionBar != null) {
            actionBar.setHomeButtonEnabled(upNavigation);
            actionBar.setDisplayHomeAsUpEnabled(upNavigation);
        }
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
        }
        return super.onOptionsItemSelected(item);
    }

    @SuppressLint("RestrictedApi")
    @Override
    public boolean onPreparePanel(int featureId, View view, Menu menu) {
        final boolean result = super.onPreparePanel(featureId, view, menu);
        showOptionalIcons(menu);
        return result;
    }

    @SuppressLint("RestrictedApi")
    static void showOptionalIcons(final Menu menu) {
        if (menu instanceof MenuBuilder) {
            ((MenuBuilder) menu).setOptionalIconsVisible(true);
        }
        for (int i = 0; i < menu.size(); i++) {
            final MenuItem item = menu.getItem(i);
            final Menu subMenu = item.getSubMenu();
            if (subMenu != null) {
                showOptionalIcons(subMenu);
            }
        }
    }
}
