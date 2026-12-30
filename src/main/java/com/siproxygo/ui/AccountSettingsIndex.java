package com.siproxygo.ui;

import android.content.Context;
import com.siproxygo.R;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class AccountSettingsIndex {

    record Entry(String key, int tabPosition, int labelRes) {}

    static final List<Entry> ENTRIES =
            List.of(
                    new Entry("status", AccountActivity.BASIC_TAB, R.string.status_message),
                    new Entry("jid", AccountActivity.BASIC_TAB, R.string.account_settings_jabber_id),
                    new Entry("password", AccountActivity.BASIC_TAB, R.string.password),
                    new Entry(
                            "nickname", AccountActivity.BASIC_TAB, R.string.account_nickname_title),
                    new Entry("enabled", AccountActivity.BASIC_TAB, R.string.account_enabled),
                    new Entry("avatar", AccountActivity.BASIC_TAB, R.string.account_image_description),
                    new Entry("change_password", AccountActivity.BASIC_TAB, R.string.change_password),
                    new Entry(
                            "resource", AccountActivity.CONNECTION_TAB, R.string.account_settings_resource),
                    new Entry("hostname", AccountActivity.CONNECTION_TAB, R.string.account_settings_hostname),
                    new Entry("port", AccountActivity.CONNECTION_TAB, R.string.account_settings_port),
                    new Entry("proxy_host", AccountActivity.CONNECTION_TAB, R.string.proxy_host),
                    new Entry("proxy_port", AccountActivity.CONNECTION_TAB, R.string.proxy_port),
                    new Entry("proxy_user", AccountActivity.CONNECTION_TAB, R.string.proxy_user),
                    new Entry("proxy_password", AccountActivity.CONNECTION_TAB, R.string.proxy_password),
                    new Entry("use_orbot", AccountActivity.CONNECTION_TAB, R.string.pref_use_my_orbot),
                    new Entry("calls", AccountActivity.CONNECTION_TAB, R.string.calls_settings_link),
                    new Entry(
                            "btbv",
                            AccountActivity.SECURITY_TAB,
                            R.string.pref_blind_trust_before_verification),
                    new Entry("show_qr_code", AccountActivity.SECURITY_TAB, R.string.show_qr_code),
                    new Entry("scan_qr_code", AccountActivity.SECURITY_TAB, R.string.scan_qr_code),
                    new Entry(
                            "clear_devices", AccountActivity.SECURITY_TAB, R.string.clear_other_devices),
                    new Entry(
                            "pinned_cert",
                            AccountActivity.SECURITY_TAB,
                            R.string.pinned_server_key_label),
                    new Entry(
                            "client_cert",
                            AccountActivity.SECURITY_TAB,
                            R.string.client_certificate_label),
                    new Entry(
                            "calls",
                            AccountActivity.FEATURES_TAB,
                            R.string.account_feature_enable_calls),
                    new Entry(
                            "correction",
                            AccountActivity.FEATURES_TAB,
                            R.string.account_feature_allow_message_edits),
                    new Entry("receipts", AccountActivity.PRIVACY_TAB, R.string.pref_confirm_messages),
                    new Entry("chat_states", AccountActivity.PRIVACY_TAB, R.string.pref_chat_states),
                    new Entry(
                            "idle", AccountActivity.PRIVACY_TAB, R.string.pref_broadcast_last_activity),
                    new Entry(
                            "share_availability",
                            AccountActivity.PRIVACY_TAB,
                            R.string.pref_share_availability),
                    new Entry("archive_prefs", AccountActivity.PRIVACY_TAB, R.string.mam_prefs),
                    new Entry("block_list", AccountActivity.PRIVACY_TAB, R.string.show_block_list),
                    new Entry("upload", AccountActivity.SERVER_TAB, R.string.server_feature_upload),
                    new Entry("archive", AccountActivity.SERVER_TAB, R.string.server_feature_archive),
                    new Entry("push", AccountActivity.SERVER_TAB, R.string.server_feature_push),
                    new Entry("blocking", AccountActivity.SERVER_TAB, R.string.server_feature_blocking),
                    new Entry(
                            "registration",
                            AccountActivity.SERVER_TAB,
                            R.string.server_feature_registration),
                    new Entry(
                            "software_version",
                            AccountActivity.SERVER_TAB,
                            R.string.server_software_version_label),
                    new Entry("all_xeps", AccountActivity.SERVER_TAB, R.string.server_all_xeps));

    private AccountSettingsIndex() {}

    static List<Entry> filter(final Context context, final String query) {
        final String needle = query == null ? "" : query.trim().toLowerCase(Locale.US);
        final List<Entry> results = new ArrayList<>();
        if (needle.isEmpty()) {
            return results;
        }
        final List<Integer> tabTitles = AccountActivity.tabTitleResources();
        for (final Entry entry : ENTRIES) {
            final String label = context.getString(entry.labelRes()).toLowerCase(Locale.US);
            final String tabName =
                    context.getString(tabTitles.get(entry.tabPosition())).toLowerCase(Locale.US);
            if (label.contains(needle) || tabName.contains(needle)) {
                results.add(entry);
            }
        }
        return results;
    }
}
