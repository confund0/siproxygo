package com.siproxygo.bisat;

import com.google.common.base.Strings;
import com.google.common.collect.ImmutableMap;
import com.siproxygo.R;
import com.siproxygo.entities.Account;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class OmemoHandler {

    public record Device(
            int id,
            String fingerprint,
            String trust,
            boolean active,
            String label,
            long lastSeen) {}

    private final XmppConnectionService service;
    private final Account account;
    private final XmppConnection connection;
    private final EventPipe pipe;
    private final Map<Jid, Map<Integer, Device>> devices = new ConcurrentHashMap<>();
    private final Set<Jid> fetching = ConcurrentHashMap.newKeySet();
    private final Set<Jid> failed = ConcurrentHashMap.newKeySet();
    private final Set<Jid> fetched = ConcurrentHashMap.newKeySet();

    public OmemoHandler(
            final XmppConnectionService service,
            final Account account,
            final XmppConnection connection,
            final EventPipe pipe) {
        this.service = service;
        this.account = account;
        this.connection = connection;
        this.pipe = pipe;
    }

    public enum Verify {
        VERIFIED,
        PENDING,
        MISMATCH,
        FAILED
    }

    public void handle(final String kind, final String json) {
        final JSONObject event = EventPipe.parse(kind, json, jid());
        if (event == null) {
            return;
        }
        final Jid address = EventPipe.jidOrNull(event.optString("jid"));
        if (address == null) {
            BisatLog.w("glue_devices_jid_bad", "account", jid());
            return;
        }
        if ("keyMismatch".equals(kind)) {
            mismatch(address, event.optInt("device"));
            return;
        }
        final var before = devices(address).keySet();
        put(address, event.optJSONArray("devices"));
        if (!before.containsAll(devices(address).keySet())) {
            fetched.remove(address.asBareJid());
        }
    }

    private void mismatch(final Jid jid, final int device) {
        BisatLog.w("glue_key_mismatch", "account", jid(), "jid", jid, "device", device);
        service.showErrorToastInUi(R.string.omemo_key_mismatch);
        service.keyStatusUpdated(null);
        if (jid.equals(account.getJid().asBareJid())) {
            service.updateAccountUi();
        }
    }

    public void fetch(final Jid jid) {
        fetch(jid, () -> {});
    }

    public void fetch(final Jid jid, final Runnable onEnd) {
        final Jid bare = jid.asBareJid();
        fetching.add(bare);
        connection.call(
                "Devices",
                glue -> glue.devices(bare.toString()),
                result -> {
                    fetching.remove(bare);
                    fetched.add(bare);
                    if (!result.ok()) {
                        failed.add(bare);
                        BisatLog.d(
                                "glue_devices_failed",
                                "account",
                                jid(),
                                "jid",
                                bare,
                                "error",
                                result.error());
                        service.keyStatusUpdated(null);
                        onEnd.run();
                        return;
                    }
                    boolean fired = false;
                    try {
                        fired = put(bare, new JSONArray(result.value()));
                        failed.remove(bare);
                    } catch (final JSONException e) {
                        failed.add(bare);
                        BisatLog.w("glue_devices_bad", "account", jid(), "jid", bare);
                    }
                    if (!fired) {
                        service.keyStatusUpdated(null);
                    }
                    onEnd.run();
                });
    }

    public boolean fetching(final Jid jid) {
        return fetching.contains(jid.asBareJid());
    }

    public boolean failed(final Jid jid) {
        return failed.contains(jid.asBareJid());
    }

    public void setTrust(final Jid jid, final int id, final String trust) {
        final Jid bare = jid.asBareJid();
        connection.call(
                "SetTrust",
                glue -> glue.setTrust(bare.toString(), id, trust),
                result -> {
                    BisatLog.d(
                            "glue_set_trust",
                            "account",
                            jid(),
                            "jid",
                            bare,
                            "device",
                            id,
                            "trust",
                            trust,
                            "error",
                            result.error());
                    if (!result.ok()) {
                        service.showErrorToastInUi(R.string.error_trustkeys_title);
                        service.updateAccountUi();
                        return;
                    }
                    final var old = devices.getOrDefault(bare, Map.of());
                    final var device = old.get(id);
                    if (device != null) {
                        final var next = new HashMap<>(old);
                        next.put(
                                id,
                                new Device(
                                        id,
                                        device.fingerprint(),
                                        trust,
                                        device.active(),
                                        device.label(),
                                        device.lastSeen()));
                        devices.put(bare, ImmutableMap.copyOf(next));
                    }
                    service.updateAccountUi();
                });
    }

    public void verifyFingerprint(
            final Jid jid, final int id, final String fingerprint, final Consumer<Verify> onDone) {
        final Jid bare = jid.asBareJid();
        connection.call(
                "VerifyFingerprint",
                glue -> glue.verifyFingerprint(bare.toString(), id, fingerprint),
                result -> {
                    final Verify verify = verify(result);
                    BisatLog.d(
                            "glue_verify_fingerprint",
                            "account",
                            jid(),
                            "jid",
                            bare,
                            "device",
                            id,
                            "outcome",
                            verify,
                            "error",
                            result.error());
                    onDone.accept(verify);
                });
    }

    static Verify verify(final ResultHandler.Result result) {
        if (!result.ok()) {
            return "fingerprintMismatch".equals(result.error().code())
                    ? Verify.MISMATCH
                    : Verify.FAILED;
        }
        return switch (result.value()) {
            case "verified" -> Verify.VERIFIED;
            case "pending" -> Verify.PENDING;
            default -> Verify.FAILED;
        };
    }

    public void clearOtherDevices(final Consumer<ResultHandler.Result> onResult) {
        connection.call("ClearOtherDevices", glue -> glue.clearOtherDevices(), onResult);
    }

    public void removeOwnDevice(final Consumer<ResultHandler.Result> onResult) {
        connection.call("RemoveOwnDevice", glue -> glue.removeOwnDevice(), onResult);
    }

    public boolean known(final Jid jid) {
        return devices.containsKey(jid.asBareJid());
    }

    public boolean unfetched(final Jid jid) {
        return !fetched.contains(jid.asBareJid());
    }

    public Map<Integer, Device> devices(final Jid jid) {
        return devices.getOrDefault(jid.asBareJid(), Map.of());
    }

    public Map.Entry<Jid, Device> find(final String fingerprint) {
        if (fingerprint == null) {
            return null;
        }
        for (final var entry : devices.entrySet()) {
            for (final Device device : entry.getValue().values()) {
                if (fingerprint.equals(device.fingerprint())) {
                    return Map.entry(entry.getKey(), device);
                }
            }
        }
        return null;
    }

    public String ownFingerprint() {
        return fingerprint(pipe.read(GoGlue::ownFingerprint, ""));
    }

    public int ownDeviceId() {
        return pipe.read(GoGlue::ownDeviceId, 0);
    }

    static String fingerprint(final String bisat) {
        if (Strings.isNullOrEmpty(bisat)) {
            return null;
        }
        return "05" + bisat.replace(" ", "").toLowerCase(Locale.ROOT);
    }

    private boolean put(final Jid jid, final JSONArray list) {
        final var next = ImmutableMap.<Integer, Device>builder();
        for (int i = 0; list != null && i < list.length(); i++) {
            final JSONObject d = list.optJSONObject(i);
            if (d == null) {
                continue;
            }
            final int id = d.optInt("id");
            next.put(
                    id,
                    new Device(
                            id,
                            fingerprint(d.optString("fingerprint")),
                            d.optString("trust"),
                            d.optBoolean("active"),
                            d.optString("label"),
                            d.optLong("lastSeen")));
        }
        final var devs = next.buildKeepingLast();
        final var old = devices.put(jid, devs);
        final boolean changed = !devs.equals(old);
        BisatLog.d(
                "glue_devices",
                "account",
                jid(),
                "jid",
                jid,
                "devices",
                devs.size(),
                "changed",
                changed);
        if (!changed) {
            return false;
        }
        service.updateConversationUi();
        service.keyStatusUpdated(null);
        if (jid.equals(account.getJid().asBareJid())) {
            service.updateAccountUi();
        }
        return true;
    }

    private String jid() {
        return account.getJid().asBareJid().toString();
    }
}
