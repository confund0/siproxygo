package com.siproxygo.ui.fragment.settings;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.EditTextPreference;
import androidx.preference.Preference;
import com.siproxygo.Config;
import com.siproxygo.R;
import com.siproxygo.bisat.BisatLog;
import com.siproxygo.persistance.FileBackend;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import net.lingala.zip4j.ZipFile;
import net.lingala.zip4j.model.ZipParameters;
import net.lingala.zip4j.model.enums.AesKeyStrength;
import net.lingala.zip4j.model.enums.EncryptionMethod;

public class AdvancedSettingsFragment extends XmppPreferenceFragment {

    private static final String DEBUG_LOGS = "bisat_debug_logs";
    private static final String EXPORT_LOGS = "bisat_export_logs";
    private static final String ZIP_PROTECT = "bisat_log_zip_protect";
    private static final String ZIP_PASSWORD = "bisat_log_zip_password";

    @Override
    public void onCreatePreferences(@Nullable Bundle savedInstanceState, @Nullable String rootKey) {
        setPreferencesFromResource(R.xml.preferences_advanced, rootKey);
        final var exportLogs = findPreference(EXPORT_LOGS);
        if (exportLogs == null) {
            throw new IllegalStateException();
        }
        exportLogs.setOnPreferenceClickListener(this::onExportLogsClicked);
        final var zipPassword = (EditTextPreference) findPreference(ZIP_PASSWORD);
        if (zipPassword != null) {
            zipPassword.setSummaryProvider(
                    preference -> {
                        final String value = ((EditTextPreference) preference).getText();
                        return value != null && !value.isEmpty()
                                ? getString(R.string.pref_bisat_log_zip_password_set)
                                : getString(R.string.pref_bisat_log_zip_password_not_set);
                    });
        }
    }

    @Override
    protected void onSharedPreferenceChanged(@NonNull String key) {
        super.onSharedPreferenceChanged(key);
        if (DEBUG_LOGS.equals(key)) {
            final var preferences = getPreferenceManager().getSharedPreferences();
            final boolean enabled = preferences != null && preferences.getBoolean(DEBUG_LOGS, false);
            BisatLog.setDebug(enabled);
        }
    }

    private boolean onExportLogsClicked(final Preference preference) {
        final Context context = requireContext().getApplicationContext();
        final var sharedPreferences = getPreferenceManager().getSharedPreferences();
        final boolean protect =
                sharedPreferences != null && sharedPreferences.getBoolean(ZIP_PROTECT, false);
        final String password = sharedPreferences == null ? null : sharedPreferences.getString(ZIP_PASSWORD, null);
        if (protect && (password == null || password.isEmpty())) {
            Toast.makeText(context, R.string.pref_bisat_log_zip_password_missing, Toast.LENGTH_LONG)
                    .show();
            return true;
        }
        final Activity activity = requireActivity();
        new Thread(
                        () -> {
                            try {
                                final File zip = zipLogs(context, protect ? password : null);
                                activity.runOnUiThread(() -> shareZip(zip));
                            } catch (final IOException e) {
                                Log.w(Config.LOGTAG, "could not export bisat logs", e);
                                activity.runOnUiThread(
                                        () ->
                                                Toast.makeText(
                                                                context,
                                                                R.string
                                                                        .pref_bisat_export_logs_failed,
                                                                Toast.LENGTH_LONG)
                                                        .show());
                            }
                        })
                .start();
        return true;
    }

    private static File zipLogs(final Context context, @Nullable final String password)
            throws IOException {
        final File exportDir = new File(context.getCacheDir(), "logs-export");
        if (!exportDir.exists() && !exportDir.mkdirs()) {
            throw new IOException("could not create " + exportDir);
        }
        final String name =
                "bisat-logs-"
                        + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date())
                        + ".zip";
        final File zipFile = new File(exportDir, name);
        if (password != null) {
            zipLogsProtected(zipFile, password, logFilesForExport());
        } else {
            zipLogsPlain(zipFile);
        }
        return zipFile;
    }

    private static void zipLogsPlain(final File zipFile) throws IOException {
        try (final ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipFile))) {
            for (final File logFile : logFilesForExport()) {
                zos.putNextEntry(new ZipEntry(logFile.getName()));
                Files.copy(logFile.toPath(), zos);
                zos.closeEntry();
            }
        }
    }

    static void zipLogsProtected(
            final File zipFile, final String password, final List<File> files)
            throws IOException {
        final ZipParameters parameters = new ZipParameters();
        parameters.setEncryptFiles(true);
        parameters.setEncryptionMethod(EncryptionMethod.AES);
        parameters.setAesKeyStrength(AesKeyStrength.KEY_STRENGTH_256);
        try (final ZipFile zip = new ZipFile(zipFile, password.toCharArray())) {
            for (final File logFile : files) {
                zip.addFile(logFile, parameters);
            }
        } catch (final net.lingala.zip4j.exception.ZipException e) {
            throw new IOException(e);
        }
    }

    private static List<File> logFilesForExport() {
        final List<File> files = new ArrayList<>(Arrays.asList(BisatLog.files()));
        final File dir = BisatLog.dir();
        if (dir == null) {
            return files;
        }
        final File[] stanzaFiles =
                dir.listFiles(
                        (d, name) -> name.startsWith("stanzas-") && name.contains(".log"));
        if (stanzaFiles != null) {
            files.addAll(Arrays.asList(stanzaFiles));
        }
        return files;
    }

    private void shareZip(final File zipFile) {
        if (!isAdded()) {
            return;
        }
        final Uri uri = FileBackend.getUriForFile(requireContext(), zipFile);
        final Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("application/zip");
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(intent, getString(R.string.pref_bisat_export_logs)));
    }

    @Override
    public void onStart() {
        super.onStart();
        requireActivity().setTitle(R.string.pref_advanced);
    }
}
