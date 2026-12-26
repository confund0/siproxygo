package com.siproxygo.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import java.util.List;
import java.util.Set;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AccountSettingsIndexTest {

    private final Application app = RuntimeEnvironment.getApplication();

    @Test
    public void proxyFindsConnectionProxyRows() {
        final List<AccountSettingsIndex.Entry> results =
                AccountSettingsIndex.filter(app, "proxy");
        assertTrue(results.size() >= 4);
        for (final var entry : results) {
            assertEquals(AccountActivity.CONNECTION_TAB, entry.tabPosition());
        }
    }

    @Test
    public void callsFindsFeaturesCallsRow() {
        final List<AccountSettingsIndex.Entry> results = AccountSettingsIndex.filter(app, "calls");
        assertTrue(
                results.stream()
                        .anyMatch(
                                entry ->
                                        entry.tabPosition() == AccountActivity.FEATURES_TAB
                                                && "calls".equals(entry.key())));
    }

    @Test
    public void editsFindsFeaturesCorrectionRow() {
        final List<AccountSettingsIndex.Entry> results = AccountSettingsIndex.filter(app, "edits");
        assertTrue(
                results.stream()
                        .anyMatch(
                                entry ->
                                        entry.tabPosition() == AccountActivity.FEATURES_TAB
                                                && "correction".equals(entry.key())));
    }

    @Test
    public void tabNameFindsThatTabsRows() {
        final List<AccountSettingsIndex.Entry> results =
                AccountSettingsIndex.filter(app, "Server");
        assertFalse(results.isEmpty());
        for (final var entry : results) {
            assertEquals(AccountActivity.SERVER_TAB, entry.tabPosition());
        }
    }

    @Test
    public void unknownQueryFindsNothing() {
        assertTrue(AccountSettingsIndex.filter(app, "zzz").isEmpty());
    }

    @Test
    public void everyEntryKeyIsInItsTabsHighlightMap() {
        for (final var entry : AccountSettingsIndex.ENTRIES) {
            final Set<String> keys = highlightKeysOf(entry.tabPosition());
            assertTrue(
                    entry.key() + " missing from tab " + entry.tabPosition(),
                    keys.contains(entry.key()));
        }
    }

    private static Set<String> highlightKeysOf(final int tabPosition) {
        if (tabPosition == AccountActivity.BASIC_TAB) {
            return BasicAccountFragment.highlightKeys();
        } else if (tabPosition == AccountActivity.CONNECTION_TAB) {
            return ConnectionAccountFragment.highlightKeys();
        } else if (tabPosition == AccountActivity.SECURITY_TAB) {
            return SecurityAccountFragment.highlightKeys();
        } else if (tabPosition == AccountActivity.FEATURES_TAB) {
            return FeaturesAccountFragment.highlightKeys();
        } else if (tabPosition == AccountActivity.PRIVACY_TAB) {
            return PrivacyAccountFragment.highlightKeys();
        } else if (tabPosition == AccountActivity.SERVER_TAB) {
            return ServerAccountFragment.highlightKeys();
        }
        throw new IllegalArgumentException("Unknown tab position " + tabPosition);
    }
}
