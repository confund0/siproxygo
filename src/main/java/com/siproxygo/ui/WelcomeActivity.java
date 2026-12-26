package com.siproxygo.ui;

import static com.siproxygo.utils.PermissionUtils.allGranted;
import static com.siproxygo.utils.PermissionUtils.writeGranted;

import android.Manifest;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.databinding.DataBindingUtil;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.siproxygo.R;
import com.siproxygo.bisat.BisatLog;
import com.siproxygo.bisat.ChatAddress;
import com.siproxygo.bisat.GlueError;
import com.siproxygo.bisat.NewChatLanding;
import com.siproxygo.databinding.ActivityWelcomeBinding;
import com.siproxygo.utils.Compatibility;
import com.siproxygo.xmpp.Jid;
import java.util.Arrays;

public class WelcomeActivity extends QrCodeScanningActivity {

    public static void launch(AppCompatActivity activity) {
        Intent intent = new Intent(activity, WelcomeActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        activity.startActivity(intent);
        activity.overridePendingTransition(0, 0);
    }

    private boolean fetching;

    @Override
    void onQrCodeScanned(final String code) {
        if (fetching) {
            return;
        }
        final String link = code.trim();
        final var outcome = ChatAddress.parse(link);
        if (outcome.error() != null && "invitePage".equals(outcome.error().code())) {
            BisatLog.d("welcome_scan", "action", "fetch_page", "host", NewChatDialog.host(link));
            fetching = true;
            new Thread(
                            () -> {
                                final var fetched = ChatAddress.fetchInvitePage(link);
                                runOnUiThread(() -> fetched(link, fetched));
                            })
                    .start();
            return;
        }
        scanned(outcome.address());
    }

    private void fetched(final String link, final ChatAddress.Outcome outcome) {
        fetching = false;
        if (isFinishing() || isDestroyed()) {
            BisatLog.d("welcome_scan", "action", "dropped");
            return;
        }
        final GlueError error = outcome.error();
        if (error == null) {
            scanned(outcome.address());
            return;
        }
        BisatLog.d("welcome_scan", "action", "fetch_failed", "code", error.code());
        final String text = NewChatDialog.describe(this, error);
        if ("noInviteLink".equals(error.code())) {
            new MaterialAlertDialogBuilder(this)
                    .setMessage(text)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(
                            R.string.open_browser, (d, which) -> NewChatDialog.browse(this, link))
                    .show();
            return;
        }
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    private void scanned(@Nullable final ChatAddress address) {
        final Jid jid = address == null ? null : NewChatDialog.jidOrNull(address.address());
        if (jid != null && NewChatLanding.of(address, false, false) == NewChatLanding.REGISTER) {
            BisatLog.d("welcome_scan", "action", "register", "domain", jid.getDomain());
            startActivity(NewChatDialog.registerIntent(this, jid));
            return;
        }
        BisatLog.d("welcome_scan", "action", "needs_account");
        Toast.makeText(this, R.string.welcome_scan_needs_account, Toast.LENGTH_LONG).show();
    }

    @Override
    protected void refreshUiReal() {}

    @Override
    protected void onBackendConnected() {}

    @Override
    public void onNewIntent(final Intent intent) {
        super.onNewIntent(intent);
        if (intent != null) {
            setIntent(intent);
        }
    }

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        if (getResources().getBoolean(R.bool.portrait_only)) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        }
        super.onCreate(savedInstanceState);
        ActivityWelcomeBinding binding =
                DataBindingUtil.setContentView(this, R.layout.activity_welcome);
        Activities.setStatusAndNavigationBarColors(this, binding.getRoot());
        setSupportActionBar(binding.toolbar);
        configureActionBar(getSupportActionBar(), false);
        setTitle(null);
        binding.registerNewAccount.setOnClickListener(
                v -> startActivity(new Intent(this, CreateAccountActivity.class)));
        binding.useExisting.setOnClickListener(
                v -> {
                    final Intent intent = new Intent(this, AccountActivity.class);
                    intent.putExtra(AccountActivity.EXTRA_NEW_ACCOUNT, true);
                    startActivity(intent);
                });
        binding.scanInvite.setOnClickListener(v -> requestPermissionAndScanQrCode());
        if (!Compatibility.hasFeatureCamera(this)) {
            binding.scanInvite.setVisibility(View.GONE);
        }
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (grantResults.length > 0) {
            if (!allGranted(grantResults) && Arrays.asList(permissions)
                    .contains(Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
                Toast.makeText(
                                this,
                                getString(
                                        R.string.no_storage_permission,
                                        getString(R.string.app_name)),
                                Toast.LENGTH_SHORT)
                        .show();
            }
        }
        if (writeGranted(grantResults, permissions)) {
            if (xmppConnectionService != null) {
                xmppConnectionService.restartFileObserverAndCheckForDeletedFiles();
            }
        }
    }
}
