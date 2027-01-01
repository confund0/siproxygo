package com.siproxygo.services;

import android.util.Log;
import androidx.annotation.NonNull;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.collect.Collections2;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.Ordering;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;
import com.google.common.util.concurrent.SettableFuture;
import com.siproxygo.Config;
import com.siproxygo.bisat.BisatLog;
import com.siproxygo.bisat.GoGlue;
import com.siproxygo.bisat.ResultHandler;
import com.siproxygo.bisat.RoomHandler;
import com.siproxygo.entities.Room;
import com.siproxygo.ui.util.ChannelFilter;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public class ChannelDiscoveryService {

    public enum Method {
        SEARCH,
        LOCAL
    }

    private static final String SEARCH_SERVICE = "api@search.jabber.network";

    private static final int MAX_RESULTS = 100;

    private final XmppConnectionService service;

    private final Cache<String, List<Room>> cache;

    ChannelDiscoveryService(XmppConnectionService service) {
        this.service = service;
        this.cache = CacheBuilder.newBuilder().expireAfterWrite(5, TimeUnit.MINUTES).build();
    }

    void cleanCache() {
        cache.invalidateAll();
    }

    void discover(
            @NonNull final String query,
            final Method method,
            final Set<String> domains,
            final OnChannelSearchResultsFound onChannelSearchResultsFound) {
        final List<String> servers =
                method == Method.SEARCH && query.isEmpty()
                        ? Ordering.natural().sortedCopy(domains)
                        : List.of();
        final String key = key(method, query, servers);
        final List<Room> result = cache.getIfPresent(key);
        if (result != null) {
            onChannelSearchResultsFound.onChannelSearchResultsFound(result);
            return;
        }
        if (method == Method.SEARCH) {
            searchChannels(query, servers, key, onChannelSearchResultsFound);
        } else {
            discoverChannelsLocalServers(query, onChannelSearchResultsFound);
        }
    }

    private void searchChannels(
            final String query,
            final List<String> servers,
            final String key,
            final OnChannelSearchResultsFound listener) {
        XmppConnection connection = null;
        for (final var account : service.getAccounts()) {
            if (account.isEnabled() && account.isOnlineAndConnected()) {
                connection = account.getXmppConnection();
                break;
            }
        }
        if (connection == null) {
            listener.onChannelSearchResultsFound(Collections.emptyList());
            return;
        }
        final List<String> queries = new ArrayList<>();
        try {
            if (servers.isEmpty()) {
                final JSONObject json = new JSONObject();
                if (query.isEmpty()) {
                    json.put("all", true);
                } else {
                    json.put("text", query);
                }
                queries.add(json.put("max", MAX_RESULTS).toString());
            }
            for (final String server : servers) {
                queries.add(
                        new JSONObject()
                                .put("text", server)
                                .put("noName", true)
                                .put("noDescription", true)
                                .put("max", MAX_RESULTS)
                                .toString());
            }
        } catch (final JSONException e) {
            throw new IllegalStateException(e);
        }
        new Search(connection, queries, new HashSet<>(servers), key, listener).next();
    }

    private final class Search {
        private final XmppConnection connection;
        private final List<String> queries;
        private final Set<String> servers;
        private final String key;
        private final OnChannelSearchResultsFound listener;
        private final Map<String, Room> rooms = new LinkedHashMap<>();
        private int index;

        private Search(
                final XmppConnection connection,
                final List<String> queries,
                final Set<String> servers,
                final String key,
                final OnChannelSearchResultsFound listener) {
            this.connection = connection;
            this.queries = queries;
            this.servers = servers;
            this.key = key;
            this.listener = listener;
        }

        private void next() {
            final String queryJson = queries.get(index);
            connection.call(
                    "SearchChannels",
                    glue -> glue.searchChannels(SEARCH_SERVICE, queryJson),
                    this::onPage);
        }

        private void onPage(final ResultHandler.Result result) {
            if (!result.ok()) {
                BisatLog.d("channel_search_failed", "error", result.error());
                if ("rateLimited".equals(result.error().code())) {
                    listener.onRateLimited(result.error().retryAfterMs());
                }
                finish(false);
                return;
            }
            try {
                final JSONArray channels =
                        new JSONObject(result.value()).getJSONArray("channels");
                for (int i = 0; i < channels.length(); i++) {
                    final Room room = room(channels.getJSONObject(i));
                    if (room != null && ChannelFilter.onServer(room.address, servers)) {
                        rooms.putIfAbsent(room.address, room);
                    }
                }
            } catch (final JSONException e) {
                BisatLog.d("channel_search_failed", "error", e.getMessage());
                finish(false);
                return;
            }
            if (++index < queries.size()) {
                next();
                return;
            }
            finish(true);
        }

        private void finish(final boolean complete) {
            final List<Room> found = new ArrayList<>(rooms.values());
            if (complete) {
                cache.put(key, found);
            }
            listener.onChannelSearchResultsFound(found);
        }
    }

    private static Room room(final JSONObject channel) throws JSONException {
        final String serviceType = channel.optString("serviceType");
        if (!serviceType.isEmpty() && !"xep-0045".equals(serviceType)) {
            return null;
        }
        final int users = channel.optInt("users", -1);
        return new Room(
                channel.getString("address"),
                channel.optString("name"),
                channel.optString("description"),
                channel.optString("language"),
                users < 0 ? null : users,
                !channel.optBoolean("open"));
    }

    private void discoverChannelsLocalServers(
            final String query, final OnChannelSearchResultsFound listener) {
        Futures.addCallback(
                getLocalMucServices(),
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(final Map<Jid, XmppConnection> localMucService) {
                        discoverChannelsLocalServers(localMucService, query, listener);
                    }

                    @Override
                    public void onFailure(@NonNull Throwable throwable) {
                        Log.d(Config.LOGTAG, "could not find muc services", throwable);
                        listener.onChannelSearchResultsFound(Collections.emptyList());
                    }
                },
                MoreExecutors.directExecutor());
    }

    private void discoverChannelsLocalServers(
            final Map<Jid, XmppConnection> localMucService,
            final String query,
            final OnChannelSearchResultsFound listener) {
        Log.d(Config.LOGTAG, "checking with " + localMucService.size() + " muc services");
        if (localMucService.isEmpty()) {
            listener.onChannelSearchResultsFound(Collections.emptyList());
            return;
        }
        if (!query.isEmpty()) {
            final List<Room> cached = cache.getIfPresent(key(Method.LOCAL, "", List.of()));
            if (cached != null) {
                final List<Room> results = copyMatching(cached, query);
                cache.put(key(Method.LOCAL, query, List.of()), results);
                listener.onChannelSearchResultsFound(results);
            }
        }
        final var roomsRoomsFuture =
                Futures.successfulAsList(
                        Collections2.transform(
                                localMucService.entrySet(),
                                e -> discoverRooms(e.getValue(), e.getKey())));
        final var roomsFuture =
                Futures.transform(
                        roomsRoomsFuture,
                        rooms -> {
                            final var builder = new ImmutableList.Builder<Room>();
                            for (final var inner : rooms) {
                                if (inner == null) {
                                    continue;
                                }
                                builder.addAll(inner);
                            }
                            return builder.build();
                        },
                        MoreExecutors.directExecutor());
        Futures.addCallback(
                roomsFuture,
                new FutureCallback<>() {
                    @Override
                    public void onSuccess(ImmutableList<Room> rooms) {
                        finishDiscoSearch(rooms, query, listener);
                    }

                    @Override
                    public void onFailure(@NonNull Throwable throwable) {
                        Log.d(Config.LOGTAG, "could not perform room search", throwable);
                        listener.onChannelSearchResultsFound(Collections.emptyList());
                    }
                },
                MoreExecutors.directExecutor());
    }

    private ListenableFuture<Collection<Room>> discoverRooms(
            final XmppConnection connection, final Jid server) {
        final ListenableFuture<List<Jid>> itemsFuture =
                call(
                        connection,
                        "DiscoItems",
                        glue -> glue.discoItems(server.toString(), ""),
                        value -> jids(new JSONArray(value), "jid"));
        final var roomsFutures =
                Futures.transformAsync(
                        itemsFuture,
                        items -> {
                            final var infoFutures =
                                    Collections2.transform(
                                            items.subList(0, Math.min(items.size(), MAX_RESULTS)),
                                            jid -> discoverRoom(connection, jid));
                            return Futures.successfulAsList(infoFutures);
                        },
                        MoreExecutors.directExecutor());
        return Futures.transform(
                roomsFutures,
                rooms -> Collections2.filter(rooms, Objects::nonNull),
                MoreExecutors.directExecutor());
    }

    private ListenableFuture<Room> discoverRoom(final XmppConnection connection, final Jid room) {
        return call(
                connection,
                "DiscoInfo",
                glue -> glue.discoInfo(room.toString(), ""),
                value -> Room.of(room, RoomHandler.infoQuery(new JSONObject(value))));
    }

    private static <T> ListenableFuture<T> call(
            final XmppConnection connection,
            final String op,
            final Function<GoGlue, String> call,
            final Parse<T> parse) {
        final SettableFuture<T> future = SettableFuture.create();
        connection.call(
                op,
                call,
                result -> {
                    if (!result.ok()) {
                        BisatLog.d("channel_disco_failed", "op", op, "error", result.error());
                        future.setException(new IllegalStateException(op + " failed"));
                        return;
                    }
                    try {
                        future.set(parse.apply(result.value()));
                    } catch (final JSONException e) {
                        BisatLog.d("channel_disco_failed", "op", op, "error", e.getMessage());
                        future.setException(e);
                    }
                });
        return future;
    }

    private interface Parse<T> {
        T apply(String value) throws JSONException;
    }

    private static List<Jid> jids(final JSONArray array, final String key) {
        final List<Jid> jids = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            final JSONObject object = key == null ? null : array.optJSONObject(i);
            final String value =
                    key == null ? array.optString(i) : object == null ? "" : object.optString(key);
            final Jid jid = Jid.Invalid.getNullForInvalid(Jid.ofOrInvalid(value));
            if (jid != null) {
                jids.add(jid);
            }
        }
        return jids;
    }

    private void finishDiscoSearch(
            final List<Room> rooms,
            final String query,
            final OnChannelSearchResultsFound listener) {
        Log.d(Config.LOGTAG, "finishDiscoSearch with " + rooms.size() + " rooms");
        final var sorted = Ordering.natural().sortedCopy(rooms);
        cache.put(key(Method.LOCAL, "", List.of()), sorted);
        if (query.isEmpty()) {
            listener.onChannelSearchResultsFound(sorted);
        } else {
            List<Room> results = copyMatching(sorted, query);
            cache.put(key(Method.LOCAL, query, List.of()), results);
            listener.onChannelSearchResultsFound(results);
        }
    }

    private static List<Room> copyMatching(List<Room> haystack, String needle) {
        ArrayList<Room> result = new ArrayList<>();
        for (Room room : haystack) {
            if (room.contains(needle)) {
                result.add(room);
            }
        }
        return result;
    }

    private ListenableFuture<Map<Jid, XmppConnection>> getLocalMucServices() {
        final List<XmppConnection> connections = new ArrayList<>();
        final List<ListenableFuture<List<Jid>>> futures = new ArrayList<>();
        for (final var account : service.getAccounts()) {
            final var connection = account.getXmppConnection();
            if (connection != null && account.isEnabled()) {
                connections.add(connection);
                futures.add(
                        call(
                                connection,
                                "RoomServices",
                                GoGlue::roomServices,
                                value -> jids(new JSONArray(value), null)));
            }
        }
        return Futures.transform(
                Futures.successfulAsList(futures),
                services -> {
                    final ImmutableMap.Builder<Jid, XmppConnection> localMucServices =
                            new ImmutableMap.Builder<>();
                    for (int i = 0; i < services.size(); i++) {
                        if (services.get(i) == null) {
                            continue;
                        }
                        for (final Jid mucService : services.get(i)) {
                            localMucServices.put(mucService, connections.get(i));
                        }
                    }
                    return localMucServices.buildKeepingLast();
                },
                MoreExecutors.directExecutor());
    }

    private static String key(final Method method, final String query, final List<String> servers) {
        return method + ":" + query + ":" + String.join(",", servers);
    }

    public interface OnChannelSearchResultsFound {
        void onChannelSearchResultsFound(List<Room> results);

        default void onRateLimited(final long retryAfterMs) {}
    }
}
