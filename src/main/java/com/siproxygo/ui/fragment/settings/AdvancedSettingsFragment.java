package com.siproxygo.ui.fragment.settings;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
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

public class AdvancedSettingsFragment extends XmppPreferenceFragment {

    private static final String DEBUG_LOGS = "bisat_debug_logs";
    private static final String EXPORT_LOGS = "bisat_export_logs";

    @Override
    public void onCreatePreferences(@Nullable Bundle savedInstanceState, @Nullable String rootKey) {
        setPreferencesFromResource(R.xml.preferences_advanced, rootKey);
        final var exportLogs = findPreference(EXPORT_LOGS);
        if (exportLogs == null) {
            throw new IllegalStateException();
        }
        exportLogs.setOnPreferenceClickListener(this::onExportLogsClicked);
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
        new Thread(
                        () -> {
                            try {
                                final File zip = zipLogs(context);
                                runOnUiThread(() -> shareZip(zip));
                            } catch (final IOException e) {
                                Log.w(Config.LOGTAG, "could not export bisat logs", e);
                                runOnUiThread(
                                        () ->
                                                Toast.makeText(
                                                                requireContext(),
                                                                R.string
                                                                        .pref_bisat_export_logs_failed,
                                                                Toast.LENGTH_LONG)
                                                        .show());
                            }
                        })
                .start();
        return true;
    }

    private static File zipLogs(final Context context) throws IOException {
        final File exportDir = new File(context.getCacheDir(), "logs-export");
        if (!exportDir.exists() && !exportDir.mkdirs()) {
            throw new IOException("could not create " + exportDir);
        }
        final String name =
                "bisat-logs-"
                        + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date())
                        + ".zip";
        final File zipFile = new File(exportDir, name);
        try (final ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipFile))) {
            for (final File logFile : logFilesForExport()) {
                zos.putNextEntry(new ZipEntry(logFile.getName()));
                Files.copy(logFile.toPath(), zos);
                zos.closeEntry();
            }
        }
        return zipFile;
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
