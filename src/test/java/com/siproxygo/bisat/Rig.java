package com.siproxygo.bisat;

import android.app.Application;
import com.siproxygo.entities.Account;
import com.siproxygo.persistance.DatabaseBackend;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;

final class Rig {

    static final String PASSWORD = "pw-Secret-4711";

    final Application app = RuntimeEnvironment.getApplication();
    final XmppConnectionService service;
    final Account account;
    final XmppConnection connection;
    final List<FakeGoGlue> glues = new ArrayList<>();

    Rig(final String jid) throws Exception {
        this(jid, true);
    }

    Rig(final String jid, final boolean dbRestored) throws Exception {
        BisatLog.init(app);
        BisatLog.setDebug(true);
        BisatClient.factory =
                (config, onEvent) -> {
                    final var glue = new FakeGoGlue(config, onEvent);
                    glues.add(glue);
                    return glue;
                };
        service = Robolectric.buildService(XmppConnectionService.class).get();
        service.databaseBackend = DatabaseBackend.getInstance(app);
        if (dbRestored) {
            service.restoredFromDatabaseLatch.countDown();
        }
        account = new Account(Jid.of(jid), PASSWORD);
        connection = new XmppConnection(account, service);
        account.setXmppConnection(connection);
        service.databaseBackend.createAccount(account);
        final Field accounts = XmppConnectionService.class.getDeclaredField("accounts");
        accounts.setAccessible(true);
        accounts.set(service, new ArrayList<>(List.of(account)));
    }

    Account addAccount(final String jid) throws Exception {
        final var account = new Account(Jid.of(jid), PASSWORD);
        final var connection = new XmppConnection(account, service);
        account.setXmppConnection(connection);
        service.databaseBackend.createAccount(account);
        final Field accounts = XmppConnectionService.class.getDeclaredField("accounts");
        accounts.setAccessible(true);
        @SuppressWarnings("unchecked")
        final List<Account> list = (List<Account>) accounts.get(service);
        list.add(account);
        return account;
    }

    Account saved() {
        for (final Account a : service.databaseBackend.getAccounts()) {
            if (a.getUuid().equals(account.getUuid())) {
                return a;
            }
        }
        throw new AssertionError("account not saved");
    }

    FakeGoGlue glue() {
        return glues.get(glues.size() - 1);
    }

    void drain() throws InterruptedException {
        drain(connection);
    }

    void drain(final XmppConnection onConnection) throws InterruptedException {
        final CountDownLatch latch = new CountDownLatch(1);
        onConnection.post(latch::countDown);
        if (!latch.await(10, TimeUnit.SECONDS)) {
            throw new AssertionError("account executor did not drain");
        }
    }

    void online(final Account onAccount) throws InterruptedException {
        final var onConnection = onAccount.getXmppConnection();
        onConnection.reconnect();
        drain(onConnection);
        glue().emitState("{\"state\":\"connected\"}");
        drain(onConnection);
        drain(onConnection);
    }

    void reconnect() throws InterruptedException {
        connection.reconnect();
        drain();
    }

    void emit(final String json) throws InterruptedException {
        glue().emitState(json);
        drain();
    }

    void emit(final String kind, final String json) throws InterruptedException {
        glue().emit(kind, json);
        drain();
        drain();
    }

    void online() throws InterruptedException {
        reconnect();
        emit("{\"state\":\"connected\"}");
        drain();
    }

    List<String> callsAfter(final int from) {
        return callsAfterFor(glue(), from);
    }

    List<String> callsAfterFor(final FakeGoGlue onGlue, final int from) {
        final var calls = List.copyOf(onGlue.calls);
        return new ArrayList<>(calls.subList(from, calls.size()));
    }

    static void waitFor(final BooleanSupplier condition) throws InterruptedException {
        for (int i = 0; i < 200 && !condition.getAsBoolean(); i++) {
            Thread.sleep(50);
        }
        if (!condition.getAsBoolean()) {
            throw new AssertionError("condition not met in 10 s");
        }
    }

    void manage(final String action) throws Exception {
        final var method =
                XmppConnectionService.class.getDeclaredMethod(
                        "manageAccountConnectionStates", String.class);
        method.setAccessible(true);
        method.invoke(service, action);
        drain();
    }

    static String log() throws IOException, InterruptedException {
        BisatLog.flush();
        final StringBuilder all = new StringBuilder();
        for (final File file : BisatLog.files()) {
            all.append(new String(Files.readAllBytes(file.toPath())));
        }
        return all.toString();
    }
}
