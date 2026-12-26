package com.siproxygo.ui;

import android.content.DialogInterface;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.databinding.DataBindingUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.siproxygo.R;
import com.siproxygo.databinding.DialogDiscoAskBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.utils.AccountUtils;
import com.siproxygo.ui.widget.AccountChoice;
import com.siproxygo.xmpp.XmppConnection;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.TreeSet;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class DiscoDialog {

    private DiscoDialog() {}

    record Item(String jid, String node, String name) {}

    public static void show(
            final XmppActivity activity,
            final Account account,
            final String address,
            final String node) {
        final String title = node.isEmpty() ? address : address + " #" + node;
        final TextView loading = new TextView(activity);
        final int pad = (int) (16 * activity.getResources().getDisplayMetrics().density);
        loading.setPadding(pad, pad, pad, pad);
        loading.setText(R.string.disco_loading);
        final ScrollView scroll = new ScrollView(activity);
        scroll.addView(loading);

        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity);
        builder.setTitle(title);
        builder.setView(scroll);
        final StringBuilder copyText = new StringBuilder();
        builder.setNegativeButton(
                R.string.copy_to_clipboard,
                (dialog, which) ->
                        activity.copyTextToClipboard(copyText.toString(), R.string.message));
        builder.setPositiveButton(R.string.close, null);
        final var dialog = builder.create();
        dialog.show();

        final XmppConnection connection = account.getXmppConnection();
        final Handler main = new Handler(Looper.getMainLooper());
        connection.call(
                "DiscoInfo",
                glue -> glue.discoInfo(address, node),
                infoResult ->
                        connection.call(
                                "DiscoItems",
                                glue -> glue.discoItems(address, node),
                                itemsResult ->
                                        main.post(
                                                () -> {
                                                    if (activity.isFinishing()
                                                            || !dialog.isShowing()) {
                                                        return;
                                                    }
                                                    final String infoJson =
                                                            infoResult.ok()
                                                                    ? infoResult.value()
                                                                    : null;
                                                    final String infoError =
                                                            infoResult.ok()
                                                                    ? null
                                                                    : infoResult
                                                                            .error()
                                                                            .shortText();
                                                    final String itemsJson =
                                                            itemsResult.ok()
                                                                    ? itemsResult.value()
                                                                    : null;
                                                    final String itemsError =
                                                            itemsResult.ok()
                                                                    ? null
                                                                    : itemsResult
                                                                            .error()
                                                                            .shortText();
                                                    final String info =
                                                            infoError != null
                                                                    ? infoError
                                                                    : infoText(infoJson);
                                                    copyText
                                                            .append(info)
                                                            .append("\n\n")
                                                            .append(
                                                                    activity.getString(
                                                                            R.string
                                                                                    .disco_items))
                                                            .append(":\n")
                                                            .append(
                                                                    itemsError != null
                                                                            ? itemsError
                                                                            : itemsText(
                                                                                    itemsJson));
                                                    scroll.removeAllViews();
                                                    scroll.addView(
                                                            body(
                                                                    activity,
                                                                    account,
                                                                    info,
                                                                    itemsError,
                                                                    itemsJson));
                                                })));
    }

    public static void ask(final XmppActivity activity) {
        final DialogDiscoAskBinding binding =
                DataBindingUtil.inflate(
                        activity.getLayoutInflater(), R.layout.dialog_disco_ask, null, false);
        final List<String> jids = AccountUtils.getEnabledAccounts(activity.xmppConnectionService);
        final List<Account> accounts = AccountChoice.accounts(activity, jids);
        final AccountChoice accountChoice =
                AccountChoice.bind(activity, binding.accountChoice, accounts, null);

        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity);
        builder.setTitle(R.string.drawer_disco);
        builder.setView(binding.getRoot());
        builder.setNegativeButton(R.string.cancel, null);
        builder.setPositiveButton(R.string.disco, null);
        final AlertDialog dialog = builder.create();

        final Runnable updateHint =
                () -> {
                    final Account account = accountChoice.get();
                    binding.addressLayout.setPlaceholderText(
                            account == null ? null : account.getJid().getDomain().toString());
                };
        final Runnable updateEnabled =
                () -> {
                    final Editable address = binding.address.getText();
                    final boolean hasAddress = address != null && !address.toString().trim().isEmpty();
                    final Button positive = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
                    if (positive != null) {
                        positive.setEnabled(hasAddress && accountChoice.get() != null);
                    }
                };
        accountChoice.setOnChanged(
                account -> {
                    updateHint.run();
                    updateEnabled.run();
                });
        binding.address.addTextChangedListener(
                new TextWatcher() {
                    @Override
                    public void beforeTextChanged(
                            final CharSequence s, final int start, final int count, final int after) {}

                    @Override
                    public void onTextChanged(
                            final CharSequence s, final int start, final int before, final int count) {}

                    @Override
                    public void afterTextChanged(final Editable s) {
                        updateEnabled.run();
                    }
                });
        updateHint.run();

        dialog.setOnShowListener(
                d -> {
                    updateEnabled.run();
                    dialog.getButton(DialogInterface.BUTTON_POSITIVE)
                            .setOnClickListener(
                                    v -> {
                                        final Account account = accountChoice.get();
                                        if (account == null) {
                                            return;
                                        }
                                        final Editable address = binding.address.getText();
                                        final Editable node = binding.node.getText();
                                        final String addressText =
                                                address == null ? "" : address.toString().trim();
                                        final String nodeText =
                                                node == null ? "" : node.toString().trim();
                                        if (addressText.isEmpty()) {
                                            return;
                                        }
                                        dialog.dismiss();
                                        show(activity, account, addressText, nodeText);
                                    });
                });
        dialog.show();
    }

    private static LinearLayout body(
            final XmppActivity activity,
            final Account account,
            final String infoText,
            @Nullable final String itemsError,
            @Nullable final String itemsJson) {
        final int pad = (int) (16 * activity.getResources().getDisplayMetrics().density);
        final LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(pad, pad, pad, pad);

        final TextView infoView = new TextView(activity);
        infoView.setTextIsSelectable(true);
        infoView.setText(infoText);
        container.addView(infoView);

        final TextView itemsHeader = new TextView(activity);
        itemsHeader.setText(activity.getString(R.string.disco_items) + ":");
        container.addView(itemsHeader);

        if (itemsError != null) {
            final TextView error = new TextView(activity);
            error.setText(itemsError);
            container.addView(error);
            return container;
        }
        final List<Item> items = parseItems(itemsJson);
        if (items.isEmpty()) {
            final TextView none = new TextView(activity);
            none.setText(R.string.disco_none);
            container.addView(none);
            return container;
        }
        for (final Item item : items) {
            final TextView row = new TextView(activity);
            row.setPadding(0, pad / 2, 0, pad / 2);
            row.setGravity(Gravity.START);
            row.setText(itemLine(item));
            row.setOnClickListener(
                    v -> show(activity, account, item.jid(), item.node()));
            container.addView(row);
        }
        return container;
    }

    static String infoText(final String json) {
        final JSONObject info = jsonObject(json);
        return "Identities:\n"
                + identitiesText(info)
                + "\n\nFeatures:\n"
                + featuresText(info)
                + "\n\nForms:\n"
                + formsText(info);
    }

    private static JSONObject jsonObject(final String json) {
        try {
            return new JSONObject(json);
        } catch (final JSONException | NullPointerException e) {
            return new JSONObject();
        }
    }

    private static String identitiesText(final JSONObject info) {
        final JSONArray array = info.optJSONArray("identities");
        if (array == null || array.length() == 0) {
            return "none";
        }
        final List<String> lines = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            final JSONObject identity = array.optJSONObject(i);
            if (identity == null) {
                continue;
            }
            final String name = identity.optString("name");
            lines.add(
                    identity.optString("category")
                            + "/"
                            + identity.optString("type")
                            + (name.isEmpty() ? "" : " " + name));
        }
        return lines.isEmpty() ? "none" : String.join("\n", lines);
    }

    private static String featuresText(final JSONObject info) {
        final JSONArray array = info.optJSONArray("features");
        if (array == null || array.length() == 0) {
            return "none";
        }
        final TreeSet<String> sorted = new TreeSet<>();
        for (int i = 0; i < array.length(); i++) {
            final String feature = array.optString(i);
            if (!feature.isEmpty()) {
                sorted.add(feature);
            }
        }
        return sorted.isEmpty() ? "none" : String.join("\n", sorted);
    }

    private static String formsText(final JSONObject info) {
        final JSONArray array = info.optJSONArray("forms");
        if (array == null || array.length() == 0) {
            return "none";
        }
        final List<String> lines = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            final JSONObject form = array.optJSONObject(i);
            if (form == null) {
                continue;
            }
            lines.add(form.optString("type"));
            final JSONObject fields = form.optJSONObject("fields");
            if (fields == null) {
                continue;
            }
            final Iterator<String> keys = fields.keys();
            while (keys.hasNext()) {
                final String var = keys.next();
                final JSONArray values = fields.optJSONArray(var);
                final List<String> vs = new ArrayList<>();
                if (values != null) {
                    for (int j = 0; j < values.length(); j++) {
                        vs.add(values.optString(j));
                    }
                }
                lines.add(var + ": " + String.join(", ", vs));
            }
        }
        return lines.isEmpty() ? "none" : String.join("\n", lines);
    }

    static List<Item> parseItems(final String json) {
        final JSONArray array;
        try {
            array = new JSONArray(json);
        } catch (final JSONException | NullPointerException e) {
            return List.of();
        }
        final List<Item> items = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            final JSONObject object = array.optJSONObject(i);
            if (object == null) {
                continue;
            }
            items.add(
                    new Item(
                            object.optString("jid"),
                            object.optString("node"),
                            object.optString("name")));
        }
        return items;
    }

    static String itemsText(final String json) {
        final List<Item> items = parseItems(json);
        if (items.isEmpty()) {
            return "none";
        }
        final List<String> lines = new ArrayList<>();
        for (final Item item : items) {
            lines.add(itemLine(item));
        }
        return String.join("\n", lines);
    }

    private static String itemLine(final Item item) {
        final StringBuilder sb = new StringBuilder();
        if (!item.name().isEmpty()) {
            sb.append(item.name()).append(" ");
        }
        sb.append(item.jid());
        if (!item.node().isEmpty()) {
            sb.append(" #").append(item.node());
        }
        return sb.toString();
    }
}
