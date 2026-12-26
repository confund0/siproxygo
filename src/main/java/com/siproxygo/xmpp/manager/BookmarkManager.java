package com.siproxygo.xmpp.manager;

import android.util.Log;
import androidx.annotation.NonNull;
import com.google.common.base.Strings;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;
import com.siproxygo.Config;
import com.siproxygo.bisat.BisatLog;
import com.siproxygo.bisat.BookmarkJson;
import com.siproxygo.bisat.GoGlue;
import com.siproxygo.bisat.ResultHandler;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.MucOptions;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.android.model.Bookmark;
import com.siproxygo.android.model.ImmutableBookmark;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;

public class BookmarkManager extends AbstractManager {

    private final XmppConnectionService service;

    private final Map<Jid, Bookmark> bookmarks = new HashMap<>();

    public BookmarkManager(final XmppConnectionService service, final XmppConnection connection) {
        super(service.getApplicationContext(), connection);
        this.service = service;
    }

    public void request() {
        connection.call("Bookmarks", GoGlue::bookmarks, this::onBookmarks);
    }

    private void onBookmarks(final ResultHandler.Result result) {
        final var account = getAccount();
        if (!result.ok()) {
            BisatLog.d(
                    "glue_bookmarks_failed",
                    "account",
                    account.getJid().asBareJid(),
                    "error",
                    result.error());
            return;
        }
        final var builder = new ImmutableMap.Builder<Jid, Bookmark>();
        try {
            final var array = new JSONArray(result.value());
            for (int i = 0; i < array.length(); i++) {
                final var bookmark = BookmarkJson.toBookmark(account, array.getJSONObject(i));
                if (bookmark != null) {
                    builder.put(bookmark.getAddress(), bookmark);
                }
            }
        } catch (final JSONException e) {
            BisatLog.w(
                    "glue_result_bad", "account", account.getJid().asBareJid(), "op", result.op());
            return;
        }
        final var bookmarks = builder.buildKeepingLast();
        final Set<Jid> previous = getBookmarkAddresses();
        for (final Bookmark bookmark : bookmarks.values()) {
            previous.remove(bookmark.getAddress().asBareJid());
            processModifiedBookmark(bookmark, true);
        }
        for (final Jid jid : previous) {
            processDeletedBookmark(jid);
        }
        setBookmarks(bookmarks);
    }

    public void processDeletedBookmark(final Jid jid) {
        final Conversation conversation = service.find(getAccount(), jid);
        if (conversation == null) {
            return;
        }
        Log.d(
                Config.LOGTAG,
                getAccount().getJid().asBareJid()
                        + ": archiving MUC "
                        + jid
                        + " after PEP update");
        service.archiveConversation(conversation, false);
    }

    public void save(final Conversation conversation, final String name) {
        final Account account = conversation.getAccount();
        final var address = conversation.getAddress();
        final String nick = Bookmark.nickOfAddress(account, address);
        final var bookmark =
                ImmutableBookmark.builder()
                        .account(account)
                        .address(address.asBareJid())
                        .nick(nick)
                        .name(Strings.emptyToNull(name))
                        .isAutoJoin(true)
                        .build();
        this.create(bookmark);
    }

    public void create(final Bookmark bookmark) {
        this.putBookmark(bookmark);
        final String json = BookmarkJson.of(bookmark);
        final ListenableFuture<Void> future =
                callForVoid("SetBookmark", glue -> glue.setBookmark(json));
        Futures.addCallback(
                future,
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(Void result) {
                        Log.d(
                                Config.LOGTAG,
                                getAccount().getJid().asBareJid() + ": bookmark pushed");
                    }

                    @Override
                    public void onFailure(@NonNull Throwable t) {
                        Log.d(
                                Config.LOGTAG,
                                getAccount().getJid().asBareJid() + ": could not create bookmark",
                                t);
                    }
                },
                MoreExecutors.directExecutor());
    }

    public void delete(final Bookmark bookmark) {
        this.removeBookmark(bookmark);
        final String room = bookmark.getAddress().asBareJid().toString();
        final ListenableFuture<Void> future =
                callForVoid("RemoveBookmark", glue -> glue.removeBookmark(room));
        Futures.addCallback(
                future,
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(Void result) {
                        Log.d(
                                Config.LOGTAG,
                                getAccount().getJid().asBareJid() + ": deleted bookmark");
                    }

                    @Override
                    public void onFailure(@NonNull Throwable t) {
                        Log.d(
                                Config.LOGTAG,
                                getAccount().getJid().asBareJid() + ": could not delete bookmark",
                                t);
                    }
                },
                MoreExecutors.directExecutor());
    }

    public void ensureBookmarkIsAutoJoin(final Conversation conversation) {
        final var account = getAccount();
        final var existingBookmark = this.getBookmark(conversation.getAddress());
        if (existingBookmark == null) {
            final var bookmark =
                    ImmutableBookmark.builder()
                            .account(account)
                            .address(conversation.getAddress().asBareJid())
                            .isAutoJoin(true)
                            .build();
            create(bookmark);
        } else {
            if (existingBookmark.isAutoJoin()) {
                return;
            }
            final var modified =
                    ImmutableBookmark.builder().from(existingBookmark).isAutoJoin(true).build();
            this.create(modified);
        }
    }

    public void processModifiedBookmark(final Bookmark bookmark, final boolean pep) {
        final var existing = this.service.find(bookmark);
        if (existing != null) {
            if (existing.getMode() != Conversation.MODE_MULTI) {
                return;
            }
            if (pep && !bookmark.isAutoJoin()) {
                Log.d(
                        Config.LOGTAG,
                        getAccount().getJid().asBareJid()
                                + ": archiving conference ("
                                + existing.getAddress()
                                + ") after receiving pep");
                service.archiveConversation(existing, false);
            } else {
                final MucOptions mucOptions =
                        getManager(MultiUserChatManager.class).getOrCreateState(existing);
                if (mucOptions.getError() == MucOptions.Error.NICK_IN_USE) {
                    final String current = mucOptions.getActualNick();
                    final String proposed = mucOptions.getProposedNickPure();
                    if (current != null && !current.equals(proposed)) {
                        Log.d(
                                Config.LOGTAG,
                                getAccount().getJid().asBareJid()
                                        + ": proposed nick changed after bookmark push "
                                        + current
                                        + "->"
                                        + proposed);
                        getManager(MultiUserChatManager.class).join(existing);
                    }
                } else {
                    getManager(MultiUserChatManager.class).checkMucRequiresRename(existing);
                }
            }
        } else if (bookmark.isAutoJoin()) {
            this.service.findOrCreateConversation(
                    getAccount(), bookmark.getFullAddress(), true, true, false);
        }
    }

    public Collection<Bookmark> getBookmarks() {
        synchronized (this.bookmarks) {
            return ImmutableList.copyOf(this.bookmarks.values());
        }
    }

    public void setBookmarks(final Map<Jid, Bookmark> bookmarks) {
        synchronized (this.bookmarks) {
            this.bookmarks.clear();
            this.bookmarks.putAll(bookmarks);
        }
    }

    public void putBookmark(final Bookmark bookmark) {
        synchronized (this.bookmarks) {
            this.bookmarks.put(bookmark.getAddress(), bookmark);
        }
    }

    public void removeBookmark(final Bookmark bookmark) {
        synchronized (this.bookmarks) {
            this.bookmarks.remove(bookmark.getAddress());
        }
    }

    public void removeBookmark(Jid jid) {
        synchronized (this.bookmarks) {
            this.bookmarks.remove(jid);
        }
    }

    public Set<Jid> getBookmarkAddresses() {
        synchronized (this.bookmarks) {
            return new HashSet<>(this.bookmarks.keySet());
        }
    }

    public Bookmark getBookmark(final Jid jid) {
        synchronized (this.bookmarks) {
            return this.bookmarks.get(jid.asBareJid());
        }
    }
}
