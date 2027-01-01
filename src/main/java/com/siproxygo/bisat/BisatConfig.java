package com.siproxygo.bisat;

import static com.siproxygo.utils.Random.SECURE_RANDOM;

import android.content.Context;
import com.google.common.base.Strings;
import com.siproxygo.BuildConfig;
import com.siproxygo.entities.Account;
import com.siproxygo.persistance.DatabaseBackend;
import java.io.File;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

public final class BisatConfig {

    private static final int STORE_KEY_BYTES = 32;

    private BisatConfig() {}

    public static File storeFile(final Context context, final Account account) {
        return new File(new File(context.getFilesDir(), "bisat"), account.getUuid() + ".db");
    }

    public static String json(
            final Context context, final DatabaseBackend database, final Account account) {
        boolean changed = false;
        if (account.getJid().isBareJid()) {
            account.setResource(randomResource());
            changed = true;
        }
        if (account.getBisatStoreKey() == null) {
            final byte[] key = new byte[STORE_KEY_BYTES];
            SECURE_RANDOM.nextBytes(key);
            account.setBisatStoreKey(Base64.getEncoder().encodeToString(key));
            changed = true;
        }
        if (changed) {
            database.updateAccount(account);
        }
        final String host = account.getHostname().trim();
        final int port = host.isEmpty() ? 0 : Math.max(0, account.getPort());
        final File store = storeFile(context, account);
        final File dir = store.getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs()) {
            BisatLog.w("bisat_store_dir_failed", "dir", dir);
        }
        final String stanzaTracePath = stanzaTracePath(account);
        final String proxy = account.proxyUrl();
        final List<String> featuresOff = featuresOff(account);
        BisatLog.d(
                "glue_config",
                "account",
                account.getJid().asBareJid(),
                "resource",
                account.getResource(),
                "host",
                host,
                "port",
                port,
                "store",
                store,
                "new_identity",
                changed,
                "proxy",
                proxy.isEmpty() ? "off" : "on",
                "features_off",
                featuresOff);
        try {
            return new JSONObject()
                    .put("jid", account.getJid().toString())
                    .put("password", account.getPassword())
                    .put("host", host)
                    .put("port", port)
                    .put("storePath", store.getAbsolutePath())
                    .put("firstCatchUp", 100)
                    .put("storeKey", account.getBisatStoreKey())
                    .put("clientName", BuildConfig.APP_NAME)
                    .put("debug", BisatLog.debug())
                    .put("stanzaTracePath", stanzaTracePath)
                    .put("proxy", proxy)
                    .put("allowSHA1", true)
                    .put(
                            "show",
                            account.isShareAvailabilityOn()
                                    ? Strings.nullToEmpty(account.getPresenceStatus().toShowString())
                                    : "")
                    .put("status", Strings.nullToEmpty(account.getPresenceStatusMessage()))
                    .put("features", featuresJson(account))
                    .put("tlsPin", Strings.nullToEmpty(account.getTlsPin()))
                    .put("btbv", account.isBtbvOn())
                    .toString();
        } catch (final JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    static String randomResource() {
        final String chars = "abcdefghijklmnopqrstuvwxyz0123456789";
        final StringBuilder resource = new StringBuilder(12);
        for (int i = 0; i < 12; i++) {
            resource.append(chars.charAt(SECURE_RANDOM.nextInt(chars.length())));
        }
        return resource.toString();
    }

    private static JSONObject featuresJson(final Account account) throws JSONException {
        return new JSONObject()
                .put("calls", account.isCallsOn())
                .put("receipts", account.isReceiptsOn())
                .put("correction", account.isCorrectionOn())
                .put("idle", account.isIdleOn())
                .put("chatStates", account.isChatStatesOn());
    }

    private static List<String> featuresOff(final Account account) {
        final List<String> off = new ArrayList<>();
        if (!account.isCallsOn()) {
            off.add("calls");
        }
        if (!account.isReceiptsOn()) {
            off.add("receipts");
        }
        if (!account.isCorrectionOn()) {
            off.add("correction");
        }
        if (!account.isIdleOn()) {
            off.add("idle");
        }
        if (!account.isChatStatesOn()) {
            off.add("chatStates");
        }
        return off;
    }

    public static String registerJson(final Context context, final Account account) {
        final String host = account.getHostname().trim();
        final int port = host.isEmpty() ? 0 : Math.max(0, account.getPort());
        try {
            return new JSONObject()
                    .put("domain", account.getDomain().toString())
                    .put("host", host)
                    .put("port", port)
                    .put("stanzaTracePath", stanzaTracePath(account))
                    .put("proxy", account.proxyUrl())
                    .put("tlsPin", Strings.nullToEmpty(account.getTlsPin()))
                    .toString();
        } catch (final JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String stanzaTracePath(final Account account) {
        if (!BuildConfig.DEBUG) {
            return "";
        }
        final File dir = BisatLog.dir();
        if (dir == null) {
            return "";
        }
        return new File(dir, "stanzas-" + account.getJid().asBareJid() + ".log")
                .getAbsolutePath();
    }
}
