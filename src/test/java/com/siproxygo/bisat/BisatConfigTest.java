package com.siproxygo.bisat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.siproxygo.AppSettings;
import com.siproxygo.entities.Account;
import java.net.URI;
import java.net.URLDecoder;
import java.util.Base64;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class BisatConfigTest {

    @Test
    public void storedResourceIsKept() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        final var config = new JSONObject(json(rig));
        assertEquals("alice@example.org/SiproxyGo.abcd", config.getString("jid"));
        assertEquals(Rig.PASSWORD, config.getString("password"));
        assertEquals("SiproxyGo", config.getString("clientName"));
        assertFalse(config.has("deviceLabel"));
        assertEquals("", config.getString("host"));
        assertEquals(0, config.getInt("port"));
        assertTrue(config.getBoolean("allowSHA1"));
        assertTrue(
                config.getString("storePath")
                        .endsWith("/bisat/" + rig.account.getUuid() + ".db"));
        assertEquals(100, config.getInt("firstCatchUp"));
    }

    @Test
    public void showAndStatusDefaultToEmpty() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        final var config = new JSONObject(json(rig));
        assertEquals("", config.getString("show"));
        assertEquals("", config.getString("status"));
    }

    @Test
    public void showAndStatusMatchAccountPresence() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.account.setPresenceStatus(
                com.siproxygo.android.xmpp.model.stanza.Presence.Availability.AWAY);
        rig.account.setPresenceStatusMessage("brb");
        final var config = new JSONObject(json(rig));
        assertEquals("away", config.getString("show"));
        assertEquals("brb", config.getString("status"));
    }

    @Test
    public void resourceAndStoreKeyMadeOnceAndSaved() throws Exception {
        final Rig rig = new Rig("alice@example.org");
        final var first = new JSONObject(json(rig));
        final var second = new JSONObject(json(rig));
        final String jid = first.getString("jid");
        assertTrue(jid, jid.matches("alice@example\\.org/[a-z0-9]{12}"));
        assertEquals(jid, second.getString("jid"));
        final String key = first.getString("storeKey");
        assertEquals(32, Base64.getDecoder().decode(key).length);
        assertEquals(key, second.getString("storeKey"));
        final var saved = rig.saved();
        assertEquals(key, saved.getBisatStoreKey());
        assertNotNull(saved.getResource());
        assertEquals(rig.account.getResource(), saved.getResource());
    }

    @Test
    public void noSecretInLog() throws Exception {
        final Rig rig = new Rig("alice@example.org");
        rig.reconnect();
        rig.emit("{\"state\":\"connected\"}");
        final String key = rig.account.getBisatStoreKey();
        assertNotNull(key);
        final String log = Rig.log();
        assertTrue(log.contains("event=glue_config"));
        assertFalse("password in log", log.contains(Rig.PASSWORD));
        assertFalse("store key in log", log.contains(key));
    }

    @Test
    public void stanzaTracePathAlwaysSetInDebugBuilds() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        final var config = new JSONObject(json(rig));
        assertTrue(
                config.getString("stanzaTracePath"),
                config.getString("stanzaTracePath")
                        .endsWith("/logs/stanzas-alice@example.org.log"));
    }

    @Test
    public void proxyEmptyByDefault() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        final var config = new JSONObject(json(rig));
        assertEquals("", config.getString("proxy"));
        final var regConfig =
                new JSONObject(BisatConfig.registerJson(rig.app, rig.account));
        assertEquals("", regConfig.getString("proxy"));
    }

    @Test
    public void proxySetGoesInBothConfigs() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.account.setProxyType("socks5");
        rig.account.setProxyHost("127.0.0.1");
        rig.account.setProxyPort(9050);
        final var config = new JSONObject(json(rig));
        assertEquals("socks5://127.0.0.1:9050", config.getString("proxy"));
        final var regConfig =
                new JSONObject(BisatConfig.registerJson(rig.app, rig.account));
        assertEquals("socks5://127.0.0.1:9050", regConfig.getString("proxy"));
    }

    @Test
    public void proxyLogLineHoldsNoPassword() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.account.setProxyType("socks5h");
        rig.account.setProxyHost("h");
        rig.account.setProxyPort(1080);
        rig.account.setProxyUser("user");
        rig.account.setProxyPassword("secret");
        rig.reconnect();
        rig.emit("{\"state\":\"connected\"}");
        final String log = Rig.log();
        assertTrue(log.contains("proxy=on"));
        assertFalse("password in log", log.contains("secret"));
    }

    @Test
    public void featuresDefaultWhenNoProxy() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        final var config = new JSONObject(json(rig));
        assertEquals("", config.getString("proxy"));
        final var features = config.getJSONObject("features");
        assertTrue(features.getBoolean("calls"));
        assertTrue(features.getBoolean("receipts"));
        assertTrue(features.getBoolean("correction"));
        assertFalse(features.getBoolean("idle"));
        assertTrue(features.getBoolean("chatStates"));
    }

    @Test
    public void proxyUrlEncodesAndDecodesUserAndPassword() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.account.setProxyType("socks5");
        rig.account.setProxyHost("x");
        rig.account.setProxyPort(1080);
        rig.account.setProxyUser("a b");
        rig.account.setProxyPassword("p:w@x");
        final String url = rig.account.proxyUrl();
        final var uri = new URI(url);
        final String userInfo = uri.getRawUserInfo();
        final int colon = userInfo.indexOf(':');
        final String user = URLDecoder.decode(userInfo.substring(0, colon), "UTF-8");
        final String password = URLDecoder.decode(userInfo.substring(colon + 1), "UTF-8");
        assertEquals("a b", user);
        assertEquals("p:w@x", password);
        assertEquals("x", uri.getHost());
        assertEquals(1080, uri.getPort());
    }

    @Test
    public void httpProxyWithNoUser() {
        final Account account = new Account(com.siproxygo.xmpp.Jid.of("a@example.org"), "pw");
        account.setProxyType("http");
        account.setProxyHost("host");
        account.setProxyPort(8118);
        assertEquals("http://host:8118", account.proxyUrl());
    }

    @Test
    public void callsOffUnderProxyWhenNotSet() {
        final Account account = new Account(com.siproxygo.xmpp.Jid.of("a@example.org"), "pw");
        assertTrue(account.isCallsOn());
        account.setProxyType("socks5");
        account.setProxyHost("h");
        account.setProxyPort(1);
        assertFalse(account.isCallsOn());
        account.setCalls(true);
        assertTrue(account.isCallsOn());
        account.setCalls(false);
        assertFalse(account.isCallsOn());
    }

    @Test
    public void eachFeatureFollowsItsSetting() {
        final Account account = new Account(com.siproxygo.xmpp.Jid.of("a@example.org"), "pw");
        assertTrue(account.isReceiptsOn());
        account.setReceipts(false);
        assertFalse(account.isReceiptsOn());

        assertTrue(account.isCorrectionOn());
        account.setCorrection(false);
        assertFalse(account.isCorrectionOn());

        assertFalse(account.isIdleOn());
        account.setIdle(true);
        assertTrue(account.isIdleOn());

        assertTrue(account.isChatStatesOn());
        account.setChatStates(false);
        assertFalse(account.isChatStatesOn());

        assertTrue(account.isBtbvOn());
        account.setBtbv(false);
        assertFalse(account.isBtbvOn());
    }

    @Test
    public void tlsPinEmptyByDefault() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        final var config = new JSONObject(json(rig));
        assertEquals("", config.getString("tlsPin"));
        final var regConfig =
                new JSONObject(BisatConfig.registerJson(rig.app, rig.account));
        assertEquals("", regConfig.getString("tlsPin"));
    }

    @Test
    public void tlsPinSetGoesInBothConfigs() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.account.setTlsPin("ab".repeat(32));
        final var config = new JSONObject(json(rig));
        assertEquals("ab".repeat(32), config.getString("tlsPin"));
        final var regConfig =
                new JSONObject(BisatConfig.registerJson(rig.app, rig.account));
        assertEquals("ab".repeat(32), regConfig.getString("tlsPin"));
    }

    @Test
    public void btbvFollowsTheAccount() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        assertTrue(new JSONObject(json(rig)).getBoolean("btbv"));
        rig.account.setBtbv(false);
        assertFalse(new JSONObject(json(rig)).getBoolean("btbv"));
    }

    @Test
    public void hiddenAvailabilitySendsNoShow() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.account.setPresenceStatus(
                com.siproxygo.android.xmpp.model.stanza.Presence.Availability.AWAY);
        assertEquals("away", new JSONObject(json(rig)).getString("show"));
        rig.account.setShareAvailability(false);
        assertEquals("", new JSONObject(json(rig)).getString("show"));
    }

    @Test
    public void registerJsonCarriesAccountProxy() throws Exception {
        final Rig rig = new Rig("alice@example.org/SiproxyGo.abcd");
        rig.account.setProxyType("http");
        rig.account.setProxyHost("h");
        rig.account.setProxyPort(8118);
        final var regConfig =
                new JSONObject(BisatConfig.registerJson(rig.app, rig.account));
        assertEquals("http://h:8118", regConfig.getString("proxy"));
    }

    @Test
    public void keysSurviveGsonRoundTrip() {
        final Account account = new Account(com.siproxygo.xmpp.Jid.of("a@example.org"), "pw");
        account.setProxyType("socks5");
        account.setProxyHost("h");
        account.setProxyPort(1080);
        account.setProxyUser("u");
        account.setProxyPassword("p");
        account.setCalls(true);
        account.setReceipts(false);
        account.setCorrection(false);
        account.setIdle(true);
        account.setChatStates(false);
        account.setBtbv(false);

        final String json = account.getContentValues().getAsString(Account.KEYS);
        final Account.Keys parsed = Account.Keys.parse(json);
        final Account roundTripped = new Account(com.siproxygo.xmpp.Jid.of("a@example.org"), "pw");
        setKeys(roundTripped, parsed);
        assertEquals("socks5://u:p@h:1080", roundTripped.proxyUrl());
        assertTrue(roundTripped.isCallsOn());
        assertFalse(roundTripped.isReceiptsOn());
        assertFalse(roundTripped.isCorrectionOn());
        assertTrue(roundTripped.isIdleOn());
        assertFalse(roundTripped.isChatStatesOn());
        assertFalse(roundTripped.isBtbvOn());
    }

    @Test
    public void oldKeysJsonWithoutNewFieldsGivesDefaults() {
        final Account.Keys parsed = Account.Keys.parse("{\"axolotl_reg_id\":7}");
        final Account account = new Account(com.siproxygo.xmpp.Jid.of("a@example.org"), "pw");
        setKeys(account, parsed);
        assertEquals("", account.proxyUrl());
        assertTrue(account.isCallsOn());
        assertTrue(account.isReceiptsOn());
        assertTrue(account.isCorrectionOn());
        assertFalse(account.isIdleOn());
        assertTrue(account.isChatStatesOn());
        assertTrue(account.isBtbvOn());
    }

    private static void setKeys(final Account account, final Account.Keys keys) {
        try {
            final var field = Account.class.getDeclaredField("keys");
            field.setAccessible(true);
            field.set(account, keys);
        } catch (final ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    public void proxyUrlValidation() {
        assertTrue(AppSettings.isValidProxyUrl("socks5://127.0.0.1:9050"));
        assertTrue(AppSettings.isValidProxyUrl("socks5h://u:p@h:1080"));
        assertTrue(AppSettings.isValidProxyUrl("http://h:8118"));
        assertFalse(AppSettings.isValidProxyUrl("socks4://h:1"));
        assertFalse(AppSettings.isValidProxyUrl("h:1080"));
        assertFalse(AppSettings.isValidProxyUrl("socks5://h"));
        assertFalse(AppSettings.isValidProxyUrl(""));
    }

    @Test
    public void orbotProxyUrlDetection() {
        assertTrue(AppSettings.isOrbotProxyUrl("socks5://127.0.0.1:9050"));
        assertTrue(AppSettings.isOrbotProxyUrl("socks5h://127.0.0.1:9050"));
        assertFalse(AppSettings.isOrbotProxyUrl("socks5://127.0.0.1:1080"));
        assertFalse(AppSettings.isOrbotProxyUrl("http://127.0.0.1:9050"));
        assertFalse(AppSettings.isOrbotProxyUrl("socks5://10.0.0.1:9050"));
        assertFalse(AppSettings.isOrbotProxyUrl(""));
    }

    private static String json(final Rig rig) {
        return BisatConfig.json(rig.app, rig.service.databaseBackend, rig.account);
    }
}
