package com.siproxygo.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.databinding.DataBindingUtil;
import androidx.fragment.app.Fragment;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.siproxygo.R;
import com.siproxygo.databinding.FragmentAccountServerBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.utils.UIHelper;
import com.siproxygo.xmpp.manager.ServerInfoManager;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.json.JSONArray;
import org.json.JSONObject;

public class ServerAccountFragment extends Fragment implements AccountTab {

    private FragmentAccountServerBinding binding;
    private final AccountHighlightAnimator highlightAnimator = new AccountHighlightAnimator();

    private boolean fetched;
    private boolean fetchFailed;
    private JSONArray features = new JSONArray();
    private long maxSize = -1;
    private String uploadJid = "";
    private boolean allFeaturesExpanded;
    private boolean allXepsExpanded;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull final LayoutInflater inflater,
            @Nullable final ViewGroup container,
            @Nullable final Bundle savedInstanceState) {
        binding =
                DataBindingUtil.inflate(
                        inflater, R.layout.fragment_account_server, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull final View view, @Nullable final Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        binding.softwareVersionRow.setTag("software_version");
        binding.softwareVersionRow.setText(
                getString(R.string.server_software_version_label)
                        + ": "
                        + getString(R.string.server_software_version_not_available));
        binding.allXepsCard.setTag("all_xeps");
        binding.allFeaturesToggle.setOnClickListener(
                v -> {
                    allFeaturesExpanded = !allFeaturesExpanded;
                    binding.allFeaturesList.setVisibility(
                            allFeaturesExpanded ? View.VISIBLE : View.GONE);
                });
        binding.allXepsToggle.setOnClickListener(
                v -> {
                    allXepsExpanded = !allXepsExpanded;
                    binding.allXepsList.setVisibility(allXepsExpanded ? View.VISIBLE : View.GONE);
                });
        binding.allFeaturesCopy.setOnClickListener(
                v -> copyToClipboard(binding.allFeaturesList.getText().toString()));
        binding.allXepsCopy.setOnClickListener(
                v -> copyToClipboard(binding.allXepsList.getText().toString()));
        refresh(getAccount());
        if (getActivity() instanceof AccountActivity accountActivity) {
            final String key = accountActivity.takePendingHighlight(AccountActivity.SERVER_TAB);
            if (key != null) {
                view.post(() -> highlight(key));
            }
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        highlightAnimator.cancel();
        binding = null;
    }

    @Override
    public void highlight(final String key) {
        if (binding == null) {
            return;
        }
        if (key.equals(binding.softwareVersionRow.getTag())) {
            highlightAnimator.flash(binding.softwareVersionRow);
            return;
        }
        if (key.equals(binding.allXepsCard.getTag())) {
            highlightAnimator.flash(binding.allXepsCard);
            return;
        }
        for (int i = 0; i < binding.featureRows.getChildCount(); i++) {
            final View child = binding.featureRows.getChildAt(i);
            if (key.equals(child.getTag())) {
                highlightAnimator.flash(child);
                return;
            }
        }
    }

    static Set<String> highlightKeys() {
        return Set.of(
                "upload",
                "archive",
                "push",
                "blocking",
                "registration",
                "software_version",
                "all_xeps");
    }

    private void copyToClipboard(final String text) {
        final var clipboard =
                (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("server", text));
        Toast.makeText(requireContext(), R.string.server_list_copied, Toast.LENGTH_SHORT).show();
    }

    private Account getAccount() {
        final var activity = getActivity();
        return activity instanceof AccountActivity accountActivity
                ? accountActivity.getAccount()
                : null;
    }

    void refresh(final Account account) {
        if (binding == null || account == null) {
            return;
        }
        final boolean online = account.isOnlineAndConnected();
        binding.offlineText.setVisibility(online ? View.GONE : View.VISIBLE);
        binding.content.setVisibility(online ? View.VISIBLE : View.GONE);
        if (!online) {
            return;
        }
        renderRows();
        if (!fetched || fetchFailed) {
            fetched = true;
            fetchFailed = false;
            fetchServerInfo(account);
            fetchUploadService(account);
            fetchSoftwareVersion(account);
        }
    }

    private void fetchServerInfo(final Account account) {
        final var future =
                account.getXmppConnection().getManager(ServerInfoManager.class).serverInfo();
        Futures.addCallback(
                future,
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(final JSONObject result) {
                        final JSONArray resultFeatures = result.optJSONArray("features");
                        features = resultFeatures == null ? new JSONArray() : resultFeatures;
                        renderRows();
                    }

                    @Override
                    public void onFailure(@NonNull final Throwable t) {
                        fetchFailed = true;
                    }
                },
                mainExecutor());
    }

    private void fetchUploadService(final Account account) {
        final var future =
                account.getXmppConnection().getManager(ServerInfoManager.class).uploadService();
        Futures.addCallback(
                future,
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(final JSONObject result) {
                        uploadJid = result.optString("jid");
                        maxSize = Math.max(0, result.optLong("maxSize"));
                        renderRows();
                    }

                    @Override
                    public void onFailure(@NonNull final Throwable t) {
                        fetchFailed = true;
                    }
                },
                mainExecutor());
    }

    private void fetchSoftwareVersion(final Account account) {
        final var future =
                account.getXmppConnection().getManager(ServerInfoManager.class).softwareVersion();
        Futures.addCallback(
                future,
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(final JSONObject result) {
                        if (binding == null) {
                            return;
                        }
                        final String name = result.optString("name");
                        final String version = result.optString("version");
                        final String os = result.optString("os");
                        final String text =
                                os.isEmpty()
                                        ? (name + " " + version).trim()
                                        : getString(
                                                R.string.server_software_version_format,
                                                name,
                                                version,
                                                os);
                        binding.softwareVersionRow.setText(
                                getString(R.string.server_software_version_label)
                                        + ": "
                                        + text);
                    }

                    @Override
                    public void onFailure(@NonNull final Throwable t) {
                        if (binding == null) {
                            return;
                        }
                        binding.softwareVersionRow.setText(
                                getString(R.string.server_software_version_label)
                                        + ": "
                                        + getString(R.string.server_software_version_not_available));
                    }
                },
                mainExecutor());
    }

    private java.util.concurrent.Executor mainExecutor() {
        return ContextCompat.getMainExecutor(requireContext());
    }

    private void renderRows() {
        if (binding == null) {
            return;
        }
        binding.featureRows.removeAllViews();
        for (final Row row : buildFeatureRows(requireContext(), features, maxSize, uploadJid)) {
            addFeatureRow(row);
        }
        final Set<String> allFeatures = effectiveFeatures();
        binding.allFeaturesList.setText(sortedFeatureList(allFeatures));
        binding.allXepsList.setText(String.join("\n", XepNames.xepsOf(allFeatures)));
    }

    private Set<String> effectiveFeatures() {
        final Set<String> set = new TreeSet<>();
        for (int i = 0; i < features.length(); i++) {
            set.add(features.optString(i));
        }
        if (!uploadJid.isEmpty()) {
            set.add("urn:xmpp:http:upload:0");
        }
        return set;
    }

    private void addFeatureRow(final Row row) {
        final LinearLayout rowView = new LinearLayout(requireContext());
        rowView.setOrientation(LinearLayout.HORIZONTAL);
        rowView.setTag(row.key());
        final ImageView icon = new ImageView(requireContext());
        icon.setImageResource(row.present() ? R.drawable.ic_check_24dp : R.drawable.ic_close_24dp);
        final int tint =
                ContextCompat.getColor(
                        requireContext(), row.present() ? R.color.green_500 : R.color.red_500);
        ImageViewCompat.setImageTintList(icon, android.content.res.ColorStateList.valueOf(tint));
        rowView.addView(icon);
        final TextView textView = new TextView(requireContext());
        textView.setText(row.label());
        rowView.addView(textView);
        binding.featureRows.addView(rowView);
    }

    public static String sortedFeatureList(final Collection<String> features) {
        final Set<String> sorted = new TreeSet<>(features);
        return String.join("\n", sorted);
    }

    public static List<Row> buildFeatureRows(
            final Context context,
            final JSONArray features,
            final long maxSize,
            final String uploadJid) {
        final Set<String> set = new HashSet<>();
        for (int i = 0; i < features.length(); i++) {
            set.add(features.optString(i));
        }
        final List<Row> rows = new ArrayList<>();
        final boolean upload = uploadJid != null && !uploadJid.isEmpty();
        final String uploadLabel =
                upload && maxSize > 0
                        ? context.getString(
                                R.string.server_feature_upload_max,
                                UIHelper.filesizeToString(maxSize))
                        : context.getString(R.string.server_feature_upload);
        rows.add(new Row("upload", uploadLabel, upload));
        rows.add(
                new Row(
                        "archive",
                        context.getString(R.string.server_feature_archive),
                        set.contains("urn:xmpp:mam:2")));
        rows.add(
                new Row(
                        "push",
                        context.getString(R.string.server_feature_push),
                        set.contains("urn:xmpp:push:0")));
        rows.add(
                new Row(
                        "blocking",
                        context.getString(R.string.server_feature_blocking),
                        set.contains("urn:xmpp:blocking")));
        rows.add(
                new Row(
                        "registration",
                        context.getString(R.string.server_feature_registration),
                        set.contains("jabber:iq:register")));
        return rows;
    }

    public record Row(String key, String label, boolean present) {}
}
