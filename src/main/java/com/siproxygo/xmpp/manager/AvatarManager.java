package com.siproxygo.xmpp.manager;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Log;
import androidx.annotation.Nullable;
import androidx.heifwriter.AvifWriter;
import androidx.heifwriter.HeifWriter;
import com.google.common.base.CaseFormat;
import com.google.common.base.Strings;
import com.google.common.hash.Hashing;
import com.google.common.hash.HashingOutputStream;
import com.google.common.io.Files;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;
import com.google.common.util.concurrent.SettableFuture;
import com.siproxygo.Config;
import com.siproxygo.bisat.BisatLog;
import com.siproxygo.bisat.GlueException;
import com.siproxygo.bisat.GoGlue;
import com.siproxygo.entities.Contact;
import com.siproxygo.entities.Conversational;
import com.siproxygo.persistance.FileBackend;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.xml.Namespace;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.XmppConnection;
import com.siproxygo.android.xmpp.NodeConfiguration;
import com.siproxygo.android.xmpp.model.avatar.Info;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import org.json.JSONException;
import org.json.JSONObject;

public class AvatarManager extends AbstractManager {

    private static final Object RENAME_LOCK = new Object();

    private static final Executor AVATAR_COMPRESSION_EXECUTOR =
            MoreExecutors.newSequentialExecutor(Executors.newSingleThreadScheduledExecutor());

    private final XmppConnectionService service;

    private final Map<String, List<Jid>> fetching = new HashMap<>();

    public AvatarManager(final XmppConnectionService service, XmppConnection connection) {
        super(service.getApplicationContext(), connection);
        this.service = service;
    }

    public ListenableFuture<NodeConfiguration.AccessModel> getPepAccessModel() {
        final var nodeConfiguration =
                getManager(PepManager.class).getNodeConfiguration(Namespace.AVATAR_DATA);
        return Futures.transform(
                nodeConfiguration,
                data -> {
                    final var accessModel = data.getValue(NodeConfiguration.ACCESS_MODEL);
                    if (Strings.isNullOrEmpty(accessModel)) {
                        throw new IllegalStateException(
                                "Access model missing from node configuration");
                    }
                    return NodeConfiguration.AccessModel.valueOf(
                            CaseFormat.LOWER_HYPHEN.to(CaseFormat.UPPER_UNDERSCORE, accessModel));
                },
                MoreExecutors.directExecutor());
    }

    public void handleAvatar(final Jid from, final String hash) {
        if (hash.isEmpty()) {
            setAvatar(from, null);
            return;
        }
        final File file = FileBackend.getAvatarFile(context, hash);
        if (file.exists()) {
            setAvatar(from, hash);
            return;
        }
        final var waiting = fetching.get(hash);
        if (waiting != null) {
            waiting.add(from);
            return;
        }
        fetching.put(hash, new ArrayList<>(List.of(from)));
        file.getParentFile().mkdirs();
        connection.call(
                "FetchAvatar",
                glue -> glue.fetchAvatar(from.toString(), hash, file.getAbsolutePath()),
                result -> {
                    final var jids = fetching.remove(hash);
                    if (!result.ok()) {
                        BisatLog.d(
                                "avatar_fetch_failed",
                                "account",
                                getAccount().getJid().asBareJid(),
                                "from",
                                from,
                                "hash",
                                hash,
                                "error",
                                result.error().code());
                        return;
                    }
                    for (final Jid jid : jids) {
                        setAvatar(jid, hash);
                    }
                });
    }

    private void setAvatar(final Jid from, @Nullable final String id) {
        if (from.isBareJid()) {
            setAvatarContact(from, id);
        } else {
            setAvatarMucUser(from, id);
        }
    }

    private void setAvatarContact(final Jid from, @Nullable final String id) {
        final var account = getAccount();
        if (account.getJid().asBareJid().equals(from)) {
            if (account.setAvatar(id)) {
                getDatabase().updateAccount(account);
                service.notifyAccountAvatarHasChanged(account);
            }
            service.getAvatarService().clear(account);
            service.updateConversationUi();
            service.updateAccountUi();
        } else {
            final Contact contact = account.getRoster().getContact(from);
            if (contact.setAvatar(id)) {
                connection.getManager(RosterManager.class).writeToDatabaseAsync();
                service.getAvatarService().clear(contact);

                final var conversation = service.find(account, from);
                if (conversation != null && conversation.getMode() == Conversational.MODE_MULTI) {
                    service.getAvatarService()
                            .clear(
                                    getManager(MultiUserChatManager.class)
                                            .getOrCreateState(conversation));
                }

                service.updateConversationUi();
                service.updateRosterUi();
            }
        }
    }

    private void setAvatarMucUser(final Jid from, final String id) {
        final var mucOptions = getManager(MultiUserChatManager.class).getState(from.asBareJid());
        final var user = mucOptions == null ? null : mucOptions.getUser(from);
        if (user == null) {
            return;
        }
        if (user.setAvatar(id)) {
            service.getAvatarService().clear(user);
            if (Strings.isNullOrEmpty(mucOptions.getAvatar())
                    && mucOptions.isPrivateAndNonAnonymous()) {
                service.getAvatarService().clear(mucOptions);
            }
            service.updateConversationUi();
            service.updateMucRosterUi();
        }
    }

    private Info resizeAndStoreAvatar(
            final Uri image, final int size, final ImageFormat format, final Integer charLimit)
            throws Exception {
        final var centerSquare = FileBackend.cropCenterSquare(context, image, size);
        final var info = resizeAndStoreAvatar(centerSquare, format, charLimit);
        centerSquare.recycle();
        return info;
    }

    private Info resizeAndStoreAvatar(
            final Bitmap centerSquare, final ImageFormat format, final Integer charLimit)
            throws Exception {
        if (charLimit == null || format == ImageFormat.PNG) {
            return resizeAndStoreAvatar(centerSquare, format, 90);
        } else {
            Info avatar = null;
            for (int quality = 90; quality >= 50; quality = quality - 2) {
                if (avatar != null) {
                    FileBackend.getAvatarFile(context, avatar.getId()).delete();
                }
                Log.d(Config.LOGTAG, "trying to save thumbnail with quality " + quality);
                avatar = resizeAndStoreAvatar(centerSquare, format, quality);
                if (avatar.getBytes() <= charLimit) {
                    return avatar;
                }
            }
            return avatar;
        }
    }

    private Info resizeAndStoreAvatar(final Bitmap image, ImageFormat format, final int quality)
            throws Exception {
        return switch (format) {
            case PNG -> resizeAndStoreAvatar(image, Bitmap.CompressFormat.PNG, quality);
            case JPEG -> resizeAndStoreAvatar(image, Bitmap.CompressFormat.JPEG, quality);
            case WEBP -> resizeAndStoreAvatar(image, Bitmap.CompressFormat.WEBP, quality);
            case HEIF -> resizeAndStoreAvatarAsHeif(image, quality);
            case AVIF -> resizeAndStoreAvatarAsAvif(image, quality);
        };
    }

    private Info resizeAndStoreAvatar(
            final Bitmap image, final Bitmap.CompressFormat format, final int quality)
            throws IOException {
        final var randomFile = new File(context.getCacheDir(), UUID.randomUUID().toString());
        final var fileOutputStream = new FileOutputStream(randomFile);
        final var hashingOutputStream = new HashingOutputStream(Hashing.sha1(), fileOutputStream);
        image.compress(format, quality, hashingOutputStream);
        hashingOutputStream.close();
        final var sha1 = hashingOutputStream.hash().toString();
        final var avatarFile = FileBackend.getAvatarFile(context, sha1);
        if (moveAvatarIntoCache(randomFile, avatarFile)) {
            return new Info(
                    sha1,
                    avatarFile.length(),
                    ImageFormat.of(format).toContentType(),
                    image.getWidth(),
                    image.getHeight());
        }
        throw new IllegalStateException(
                String.format("Could not move file to %s", avatarFile.getAbsolutePath()));
    }

    private Info resizeAndStoreAvatarAsHeif(final Bitmap image, final int quality)
            throws Exception {
        final var randomFile = new File(context.getCacheDir(), UUID.randomUUID().toString());
        try (final var fileOutputStream = new FileOutputStream(randomFile);
                final var heifWriter =
                        new HeifWriter.Builder(
                                        fileOutputStream.getFD(),
                                        image.getWidth(),
                                        image.getHeight(),
                                        HeifWriter.INPUT_MODE_BITMAP)
                                .setMaxImages(1)
                                .setQuality(quality)
                                .build()) {

            heifWriter.start();
            heifWriter.addBitmap(image);
            heifWriter.stop(3_000);
        }
        final var width = image.getWidth();
        final var height = image.getHeight();
        checkDecoding(randomFile, ImageFormat.HEIF, width, height);
        return storeAsAvatar(randomFile, ImageFormat.HEIF, width, height);
    }

    private Info resizeAndStoreAvatarAsAvif(final Bitmap image, final int quality)
            throws Exception {
        final var randomFile = new File(context.getCacheDir(), UUID.randomUUID().toString());
        try (final var fileOutputStream = new FileOutputStream(randomFile);
                final var avifWriter =
                        new AvifWriter.Builder(
                                        fileOutputStream.getFD(),
                                        image.getWidth(),
                                        image.getHeight(),
                                        AvifWriter.INPUT_MODE_BITMAP)
                                .setMaxImages(1)
                                .setQuality(quality)
                                .build()) {
            avifWriter.start();
            avifWriter.addBitmap(image);
            avifWriter.stop(3_000);
        }
        final var width = image.getWidth();
        final var height = image.getHeight();
        checkDecoding(randomFile, ImageFormat.AVIF, width, height);
        return storeAsAvatar(randomFile, ImageFormat.AVIF, width, height);
    }

    private void checkDecoding(
            final File randomFile, final ImageFormat format, final int width, final int height) {
        var readCheck = BitmapFactory.decodeFile(randomFile.getAbsolutePath());
        if (readCheck == null) {
            throw new ImageCompressionException(
                    String.format("%s image was null after trying to decode", format));
        }
        if (readCheck.getWidth() != width || readCheck.getHeight() != height) {
            readCheck.recycle();
            throw new ImageCompressionException(String.format("%s had wrong image bounds", format));
        }
        readCheck.recycle();
    }

    private Info storeAsAvatar(
            final File randomFile, final ImageFormat type, final int width, final int height)
            throws IOException {
        final var sha1 = Files.asByteSource(randomFile).hash(Hashing.sha1()).toString();
        final var avatarFile = FileBackend.getAvatarFile(context, sha1);
        if (moveAvatarIntoCache(randomFile, avatarFile)) {
            return new Info(sha1, avatarFile.length(), type.toContentType(), width, height);
        }
        throw new IllegalStateException(
                String.format("Could not move file to %s", avatarFile.getAbsolutePath()));
    }

    private ListenableFuture<Info> uploadAvatar(final Uri image) {
        return Futures.transformAsync(
                hasAlphaChannel(image),
                hasAlphaChannel -> uploadAvatar(image, hasAlphaChannel),
                MoreExecutors.directExecutor());
    }

    private ListenableFuture<Info> uploadAvatar(final Uri image, final boolean hasAlphaChannel) {
        if (hasAlphaChannel) {
            return resizeAndStoreAvatarAsync(
                    image, Config.AVATAR_THUMBNAIL_SIZE / 2, ImageFormat.PNG);
        }
        return resizeAndStoreAvatarAsync(
                image,
                Config.AVATAR_THUMBNAIL_SIZE,
                ImageFormat.JPEG,
                Config.AVATAR_THUMBNAIL_CHAR_LIMIT);
    }

    private ListenableFuture<Boolean> hasAlphaChannel(final Uri image) {
        return Futures.submit(
                () -> {
                    final var cropped =
                            FileBackend.cropCenterSquare(context, image, Config.AVATAR_FULL_SIZE);
                    final var hasAlphaChannel = FileBackend.hasAlpha(cropped);
                    cropped.recycle();
                    return hasAlphaChannel;
                },
                AVATAR_COMPRESSION_EXECUTOR);
    }

    private ListenableFuture<Info> resizeAndStoreAvatarAsync(
            final Uri image, final int size, final ImageFormat format) {
        return resizeAndStoreAvatarAsync(image, size, format, null);
    }

    private ListenableFuture<Info> resizeAndStoreAvatarAsync(
            final Uri image, final int size, final ImageFormat format, final Integer charLimit) {
        return Futures.submit(
                () -> resizeAndStoreAvatar(image, size, format, charLimit),
                AVATAR_COMPRESSION_EXECUTOR);
    }

    private ListenableFuture<Void> publish(final Info avatar, final boolean open) {
        final var file = FileBackend.getAvatarFile(context, avatar.getId());
        final SettableFuture<Void> published = SettableFuture.create();
        connection.call(
                "PublishAvatar",
                glue ->
                        glue.publishAvatar(
                                file.getAbsolutePath(),
                                avatar.getType(),
                                avatar.getWidth(),
                                avatar.getHeight(),
                                open),
                result -> {
                    if (!result.ok()) {
                        published.setException(
                                new IllegalStateException(result.error().shortText()));
                        return;
                    }
                    final String hash;
                    try {
                        hash = new JSONObject(result.value()).getString("hash");
                    } catch (final JSONException e) {
                        published.setException(e);
                        return;
                    }
                    setAvatar(getAccount().getJid().asBareJid(), hash);
                    published.set(null);
                });
        return published;
    }

    public ListenableFuture<Void> publishRoomAvatar(final Jid room, final Uri image) {
        return Futures.transformAsync(
                uploadAvatar(image),
                avatar -> publishRoom(room, avatar),
                MoreExecutors.directExecutor());
    }

    private ListenableFuture<Void> publishRoom(final Jid room, final Info avatar) {
        final var file = FileBackend.getAvatarFile(context, avatar.getId());
        final SettableFuture<Void> published = SettableFuture.create();
        connection.call(
                "SetRoomAvatar",
                glue -> glue.setRoomAvatar(room.toString(), file.getAbsolutePath(), avatar.getType()),
                result -> {
                    if (!result.ok()) {
                        published.setException(new GlueException(result.error()));
                        return;
                    }
                    final String hash;
                    try {
                        hash = new JSONObject(result.value()).getString("hash");
                    } catch (final JSONException e) {
                        published.setException(e);
                        return;
                    }
                    setAvatar(room, hash);
                    published.set(null);
                });
        return published;
    }

    public ListenableFuture<Void> deleteRoomAvatar(final Jid room) {
        final SettableFuture<Void> deleted = SettableFuture.create();
        connection.call(
                "DeleteRoomAvatar",
                glue -> glue.deleteRoomAvatar(room.toString()),
                result -> {
                    if (!result.ok()) {
                        deleted.setException(new GlueException(result.error()));
                        return;
                    }
                    setAvatar(room, null);
                    deleted.set(null);
                });
        return deleted;
    }

    public ListenableFuture<Void> uploadAndPublish(final Uri image, final boolean open) {
        return Futures.transformAsync(
                uploadAvatar(image), avatar -> publish(avatar, open), MoreExecutors.directExecutor());
    }

    public boolean hasPepToVCardConversion() {
        return getManager(DiscoManager.class).hasAccountFeature(Namespace.AVATAR_CONVERSION);
    }

    public ListenableFuture<Void> delete() {
        final SettableFuture<Void> deleted = SettableFuture.create();
        connection.call(
                "DeleteAvatar",
                GoGlue::deleteAvatar,
                result -> {
                    if (result.ok()) {
                        deleted.set(null);
                    } else {
                        deleted.setException(
                                new IllegalStateException(result.error().shortText()));
                    }
                });
        return deleted;
    }

    public ListenableFuture<Boolean> hasAvatar(final Jid address) {
        final SettableFuture<Boolean> has = SettableFuture.create();
        connection.call(
                "AvatarMetadata",
                glue -> glue.avatarMetadata(address.toString()),
                result -> {
                    if (!result.ok()) {
                        BisatLog.d(
                                "avatar_metadata_failed",
                                "account",
                                getAccount().getJid().asBareJid(),
                                "jid",
                                address,
                                "error",
                                result.error().code());
                        has.set(true);
                        return;
                    }
                    try {
                        has.set(!new JSONObject(result.value()).getString("hash").isEmpty());
                    } catch (final JSONException e) {
                        has.setException(e);
                    }
                });
        return has;
    }

    private static boolean moveAvatarIntoCache(final File randomFile, final File destination) {
        synchronized (RENAME_LOCK) {
            if (destination.exists()) {
                return true;
            }
            final var directory = destination.getParentFile();
            if (directory != null && directory.mkdirs()) {
                Log.d(
                        Config.LOGTAG,
                        "create avatar cache directory: " + directory.getAbsolutePath());
            }
            return randomFile.renameTo(destination);
        }
    }

    private static final class ImageCompressionException extends IllegalStateException {
        ImageCompressionException(final String message) {
            super(message);
        }
    }

    public enum ImageFormat {
        PNG,
        JPEG,
        WEBP,
        HEIF,
        AVIF;

        public String toContentType() {
            return switch (this) {
                case WEBP -> "image/webp";
                case PNG -> "image/png";
                case JPEG -> "image/jpeg";
                case AVIF -> "image/avif";
                case HEIF -> "image/heif";
            };
        }

        public static ImageFormat of(final Bitmap.CompressFormat compressFormat) {
            return switch (compressFormat) {
                case PNG -> PNG;
                case WEBP -> WEBP;
                case JPEG -> JPEG;
                default -> throw new AssertionError("Not implemented");
            };
        }
    }
}
