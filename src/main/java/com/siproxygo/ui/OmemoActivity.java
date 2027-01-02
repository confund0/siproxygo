package com.siproxygo.ui;

import android.content.res.ColorStateList;
import android.os.Build;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.Toast;
import androidx.annotation.ColorRes;
import androidx.annotation.DrawableRes;
import androidx.annotation.StringRes;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.databinding.DataBindingUtil;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import de.gultsch.common.MiniUri;
import com.siproxygo.R;
import com.siproxygo.crypto.axolotl.FingerprintStatus;
import com.siproxygo.crypto.axolotl.XmppAxolotlSession;
import com.siproxygo.databinding.DialogOmemoTrustBinding;
import com.siproxygo.databinding.ItemDeviceFingerprintBinding;
import com.siproxygo.entities.Account;
import com.siproxygo.ui.util.ListRowMenu;
import com.siproxygo.utils.CryptoHelper;
import com.siproxygo.utils.UIHelper;
import java.util.function.Consumer;

public abstract class OmemoActivity extends QrCodeScanningActivity {

    protected String mSelectedFingerprint;

    protected MiniUri.Xmpp mPendingFingerprintVerificationUri = null;

    private boolean showKeyRowMenu(final View v) {
        final Object fingerprint = v.getTag(R.id.TAG_FINGERPRINT);
        final Object fingerprintStatus = v.getTag(R.id.TAG_FINGERPRINT_STATUS);
        if (!(fingerprint instanceof String)
                || !(fingerprintStatus instanceof FingerprintStatus status)) {
            return false;
        }
        this.mSelectedFingerprint = (String) fingerprint;
        final PopupMenu popup = new PopupMenu(this, v);
        getMenuInflater().inflate(R.menu.omemo_key_context, popup.getMenu());
        final Menu menu = popup.getMenu();
        menu.findItem(R.id.verify_scan)
                .setVisible(
                        !(this instanceof TrustKeysActivity)
                                && status.isActive()
                                && !status.isVerified());
        popup.setOnMenuItemClickListener(this::onKeyRowItemSelected);
        return ListRowMenu.show(popup);
    }

    private boolean onKeyRowItemSelected(final MenuItem item) {
        final var itemId = item.getItemId();
        if (itemId == R.id.copy_omemo_key) {
            copyOmemoFingerprint(mSelectedFingerprint);
            return true;
        } else if (itemId == R.id.verify_scan) {
            requestPermissionAndScanQrCode();
            return true;
        } else {
            return false;
        }
    }

    public void showEnterOmemoLinkDialog() {
        final EditText field = new EditText(this);
        field.setHint("xmpp:user@example.org?omemo-sid-123=…");
        field.setSingleLine(false);
        final int padding = getResources().getDimensionPixelSize(R.dimen.card_padding_list);
        final FrameLayout box = new FrameLayout(this);
        box.setPadding(padding * 2, padding, padding * 2, 0);
        box.addView(field);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.enter_omemo_link)
                .setView(box)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(
                        R.string.ok, (d, which) -> onQrCodeScanned(field.getText().toString()))
                .show();
    }

    protected void onQrCodeScanned(final String code) {
        final MiniUri miniUri;
        try {
            miniUri = MiniUri.tryParse(code.trim());
        } catch (final IllegalArgumentException e) {
            Toast.makeText(this, R.string.invalid_barcode, Toast.LENGTH_LONG).show();
            return;
        }
        if (miniUri instanceof MiniUri.Xmpp xmpp && xmpp.isAddress()) {
            if (xmppConnectionServiceBound) {
                processFingerprintVerification(xmpp);
            } else {
                this.mPendingFingerprintVerificationUri = xmpp;
            }
        } else if (miniUri instanceof MiniUri.Transformable transformable
                && transformable.transform() instanceof MiniUri.Xmpp xmpp
                && xmpp.isAddress()) {
            if (xmppConnectionServiceBound) {
                processFingerprintVerification(xmpp);
            } else {
                this.mPendingFingerprintVerificationUri = xmpp;
            }
        } else {
            Toast.makeText(this, R.string.invalid_barcode, Toast.LENGTH_LONG).show();
        }
    }

    protected abstract void processFingerprintVerification(MiniUri.Xmpp uri);

    protected void copyOmemoFingerprint(String fingerprint) {
        if (copyTextToClipboard(
                        CryptoHelper.prettifyFingerprint(fingerprint.substring(2)),
                        R.string.omemo_fingerprint)
                && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(this, R.string.toast_message_omemo_fingerprint, Toast.LENGTH_SHORT)
                    .show();
        }
    }

    protected void addFingerprintRow(
            LinearLayout keys, final XmppAxolotlSession session, boolean highlight) {
        final Account account = session.getAccount();
        final String fingerprint = session.getFingerprint();
        addFingerprintRowWithListeners(
                keys,
                session.getAccount(),
                fingerprint,
                highlight,
                session.getTrust(),
                true,
                true,
                trust ->
                        account.getAxolotlService()
                                .setFingerprintTrust(fingerprint, FingerprintStatus.of(trust, true)));
    }

    protected void addFingerprintRowWithListeners(
            LinearLayout keys,
            final Account account,
            final String fingerprint,
            boolean highlight,
            FingerprintStatus status,
            boolean showTag,
            boolean offerVerified,
            Consumer<FingerprintStatus.Trust> onTrust) {
        ItemDeviceFingerprintBinding binding =
                DataBindingUtil.inflate(
                        getLayoutInflater(), R.layout.item_device_fingerprint, keys, true);
        binding.getRoot().setTag(R.id.TAG_FINGERPRINT, fingerprint);
        showTrust(binding, status);
        final int textColor =
                status.isActive()
                        ? com.google.android.material.R.attr.colorOnSurface
                        : com.google.android.material.R.attr.colorOnSurfaceVariant;
        binding.key.setTextColor(MaterialColors.getColor(binding.key, textColor));
        binding.keyType.setTextColor(MaterialColors.getColor(binding.keyType, textColor));

        final View.OnClickListener open =
                v -> showTrustDialog(binding, account, fingerprint, offerVerified, onTrust);
        binding.getRoot().setOnClickListener(open);
        binding.key.setOnClickListener(open);
        binding.keyType.setOnClickListener(open);
        final View.OnLongClickListener menu = v -> showKeyRowMenu(binding.getRoot());
        binding.getRoot().setOnLongClickListener(menu);
        binding.key.setOnLongClickListener(menu);
        binding.keyType.setOnLongClickListener(menu);
        binding.keyTypeRow.setVisibility(showTag ? View.VISIBLE : View.GONE);
        binding.deviceIdPill.setVisibility(View.GONE);
        binding.keyType.setVisibility(View.GONE);
        if (highlight) {
            binding.keyType.setTextColor(
                    MaterialColors.getColor(
                            binding.keyType,
                            com.google.android.material.R.attr.colorPrimaryVariant));
        }

        final var found = account.getAxolotlService().getDevice(fingerprint);
        if (found != null && found.id() != 0) {
            binding.deviceIdPill.setText(getString(R.string.omemo_device_id_pill, found.id()));
            binding.deviceIdPill.setVisibility(View.VISIBLE);
            String text = found.label();
            if (found.lastSeen() > 0) {
                final String seen =
                        getString(
                                R.string.last_seen,
                                UIHelper.readableTimeDifferenceFull(this, found.lastSeen()));
                text = text.isEmpty() ? seen : text + " · " + seen;
            }
            binding.keyType.setText(text);
            binding.keyType.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
            binding.keyTypeRow.setVisibility(View.VISIBLE);
        }
        if (highlight) {
            final CharSequence label = binding.keyType.getText();
            final String origin = getString(R.string.omemo_message_origin);
            binding.keyType.setText(
                    binding.keyType.getVisibility() == View.VISIBLE && label.length() > 0
                            ? label + " · " + origin
                            : origin);
            binding.keyType.setVisibility(View.VISIBLE);
            binding.keyTypeRow.setVisibility(View.VISIBLE);
        }
        binding.key.setText(CryptoHelper.prettifyFingerprint(fingerprint.substring(2)));
    }

    public void showWipePepDialog(final Account account) {
        final MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this);
        builder.setTitle(getString(R.string.clear_other_devices));
        builder.setIconAttribute(android.R.attr.alertDialogIcon);
        builder.setMessage(getString(R.string.clear_other_devices_desc));
        builder.setNegativeButton(getString(R.string.cancel), null);
        builder.setPositiveButton(
                getString(R.string.accept),
                (dialog, which) ->
                        account.getAxolotlService()
                                .clearOtherDevices(
                                        result ->
                                                runOnUiThread(
                                                        () -> {
                                                            if (!result.ok()) {
                                                                Toast.makeText(
                                                                                this,
                                                                                result.error()
                                                                                        .shortText(),
                                                                                Toast.LENGTH_LONG)
                                                                        .show();
                                                            }
                                                        })));
        builder.create().show();
    }

    private void showTrustDialog(
            final ItemDeviceFingerprintBinding row,
            final Account account,
            final String fingerprint,
            final boolean offerVerified,
            final Consumer<FingerprintStatus.Trust> onTrust) {
        final var status = (FingerprintStatus) row.getRoot().getTag(R.id.TAG_FINGERPRINT_STATUS);
        final DialogOmemoTrustBinding dialog =
                DataBindingUtil.inflate(
                        getLayoutInflater(), R.layout.dialog_omemo_trust, null, false);
        dialog.key.setText(CryptoHelper.prettifyFingerprint(fingerprint.substring(2)));
        dialog.inactive.setVisibility(status.isActive() ? View.GONE : View.VISIBLE);
        dialog.trustVerified.setVisibility(offerVerified ? View.VISIBLE : View.GONE);
        final int current = choiceOf(status.getTrust());
        if (current != View.NO_ID) {
            dialog.choices.check(current);
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(trustDialogTitle(account, fingerprint))
                .setView(dialog.getRoot())
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(
                        R.string.apply,
                        (d, which) -> {
                            final int chosen = dialog.choices.getCheckedRadioButtonId();
                            if (chosen == View.NO_ID || chosen == current) {
                                return;
                            }
                            final FingerprintStatus.Trust trust = trustOf(chosen);
                            onTrust.accept(trust);
                            if (!offerVerified) {
                                showTrust(row, FingerprintStatus.of(trust, status.isActive()));
                            }
                        })
                .show();
    }

    private String trustDialogTitle(final Account account, final String fingerprint) {
        final var found = account.getAxolotlService().getDevice(fingerprint);
        if (found == null || found.id() == 0) {
            return getString(R.string.omemo_fingerprint);
        }
        final String id = getString(R.string.omemo_device_id_pill, found.id());
        return found.label().isEmpty() ? id : id + " · " + found.label();
    }

    private static void showTrust(
            final ItemDeviceFingerprintBinding row, final FingerprintStatus status) {
        final TrustGlyph glyph = trustGlyph(status);
        final var view = row.trustState;
        row.getRoot().setTag(R.id.TAG_FINGERPRINT_STATUS, status);
        view.setImageResource(glyph.icon());
        ImageViewCompat.setImageTintList(
                view, ColorStateList.valueOf(ContextCompat.getColor(view.getContext(), glyph.tint())));
        view.setContentDescription(view.getContext().getString(glyph.label()));
        view.setAlpha(status.isActive() ? 1.0f : 0.4368f);
    }

    record TrustGlyph(@DrawableRes int icon, @ColorRes int tint, @StringRes int label) {}

    static TrustGlyph trustGlyph(final FingerprintStatus status) {
        return switch (status.getTrust()) {
            case UNTRUSTED, COMPROMISED ->
                    new TrustGlyph(
                            R.drawable.ic_close_24dp, R.color.gray_500, R.string.omemo_trust_off);
            case UNDECIDED ->
                    new TrustGlyph(
                            R.drawable.ic_help_24dp,
                            R.color.amber_700,
                            R.string.omemo_trust_undecided);
            case TRUSTED ->
                    new TrustGlyph(
                            R.drawable.ic_check_24dp, R.color.green_700, R.string.omemo_trust_on);
            case VERIFIED, VERIFIED_X509 ->
                    new TrustGlyph(
                            R.drawable.ic_verified_user_24dp,
                            R.color.green_700,
                            R.string.omemo_trust_verified);
        };
    }

    static int choiceOf(final FingerprintStatus.Trust trust) {
        return switch (trust) {
            case UNTRUSTED, COMPROMISED -> R.id.trust_off;
            case TRUSTED -> R.id.trust_on;
            case VERIFIED, VERIFIED_X509 -> R.id.trust_verified;
            case UNDECIDED -> View.NO_ID;
        };
    }

    static FingerprintStatus.Trust trustOf(final int choice) {
        if (choice == R.id.trust_on) {
            return FingerprintStatus.Trust.TRUSTED;
        }
        if (choice == R.id.trust_verified) {
            return FingerprintStatus.Trust.VERIFIED;
        }
        return FingerprintStatus.Trust.UNTRUSTED;
    }
}
