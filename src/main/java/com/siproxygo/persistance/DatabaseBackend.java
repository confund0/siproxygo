package com.siproxygo.persistance;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Environment;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;
import com.google.common.base.Stopwatch;
import com.google.common.base.Strings;
import com.google.common.collect.Collections2;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.common.collect.Iterables;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.siproxygo.Config;
import com.siproxygo.entities.Account;
import com.siproxygo.entities.Contact;
import com.siproxygo.entities.Conversation;
import com.siproxygo.entities.IndividualMessage;
import com.siproxygo.entities.Message;
import com.siproxygo.entities.PresenceTemplate;
import com.siproxygo.entities.RoomInvite;
import com.siproxygo.services.ShortcutService;
import com.siproxygo.services.XmppConnectionService;
import com.siproxygo.utils.CryptoHelper;
import com.siproxygo.utils.CursorUtils;
import com.siproxygo.utils.FtsUtils;
import com.siproxygo.utils.MimeUtils;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.xmpp.mam.MamReference;
import com.siproxygo.android.xml.XmlElementReader;
import com.siproxygo.android.xmpp.EntityCapabilities;
import com.siproxygo.android.xmpp.EntityCapabilities2;
import com.siproxygo.android.xmpp.StreamElementWriter;
import com.siproxygo.android.xmpp.model.disco.info.InfoQuery;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.security.cert.CertificateEncodingException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.jxmpp.jid.parts.Localpart;
import org.jxmpp.stringprep.XmppStringprepException;

public class DatabaseBackend extends SQLiteOpenHelper {

    private static final String DATABASE_NAME = "history";
    private static final int DATABASE_VERSION = 58;

    private static boolean requiresMessageIndexRebuild = false;
    private static DatabaseBackend instance = null;
    private static final String CREATE_CONTACTS_STATEMENT =
            "create table "
                    + Contact.TABLENAME
                    + "("
                    + Contact.ACCOUNT
                    + " TEXT, "
                    + Contact.SERVERNAME
                    + " TEXT, "
                    + Contact.SYSTEMNAME
                    + " TEXT,"
                    + Contact.PRESENCE_NAME
                    + " TEXT,"
                    + Contact.JID
                    + " TEXT,"
                    + Contact.KEYS
                    + " TEXT,"
                    + Contact.PHOTOURI
                    + " TEXT,"
                    + Contact.OPTIONS
                    + " NUMBER,"
                    + Contact.SYSTEMACCOUNT
                    + " NUMBER, "
                    + Contact.AVATAR
                    + " TEXT, "
                    + Contact.LAST_PRESENCE
                    + " TEXT, "
                    + Contact.LAST_TIME
                    + " NUMBER, "
                    + Contact.RTP_CAPABILITY
                    + " TEXT,"
                    + Contact.GROUPS
                    + " TEXT, FOREIGN KEY("
                    + Contact.ACCOUNT
                    + ") REFERENCES "
                    + Account.TABLENAME
                    + "("
                    + Account.UUID
                    + ") ON DELETE CASCADE, UNIQUE("
                    + Contact.ACCOUNT
                    + ", "
                    + Contact.JID
                    + ") ON CONFLICT REPLACE);";

    private static final String CREATE_PRESENCE_TEMPLATES_STATEMENT =
            "CREATE TABLE "
                    + PresenceTemplate.TABELNAME
                    + "("
                    + PresenceTemplate.UUID
                    + " TEXT, "
                    + PresenceTemplate.LAST_USED
                    + " NUMBER,"
                    + PresenceTemplate.MESSAGE
                    + " TEXT,"
                    + PresenceTemplate.STATUS
                    + " TEXT,"
                    + "UNIQUE("
                    + PresenceTemplate.MESSAGE
                    + ","
                    + PresenceTemplate.STATUS
                    + ") ON CONFLICT REPLACE);";

    private static final String CREATE_INVITES_STATEMENT =
            "CREATE TABLE "
                    + RoomInvite.TABLENAME
                    + "("
                    + RoomInvite.UUID
                    + " TEXT PRIMARY KEY, "
                    + RoomInvite.KIND
                    + " TEXT NOT NULL DEFAULT '"
                    + RoomInvite.KIND_ROOM
                    + "', "
                    + RoomInvite.ACCOUNT
                    + " TEXT, "
                    + RoomInvite.ROOM
                    + " TEXT, "
                    + RoomInvite.INVITER
                    + " TEXT, "
                    + RoomInvite.REASON
                    + " TEXT, "
                    + RoomInvite.PASSWORD
                    + " TEXT, "
                    + RoomInvite.DIRECT
                    + " NUMBER, "
                    + RoomInvite.RECEIVED
                    + " NUMBER, "
                    + RoomInvite.STATE
                    + " TEXT, "
                    + RoomInvite.CHANGED
                    + " NUMBER, FOREIGN KEY("
                    + RoomInvite.ACCOUNT
                    + ") REFERENCES "
                    + Account.TABLENAME
                    + "("
                    + Account.UUID
                    + ") ON DELETE CASCADE);";

    private static final String CREATE_CAPS_CACHE_TABLE =
            "CREATE TABLE caps_cache (caps TEXT, caps2 TEXT, disco_info TEXT, UNIQUE (caps), UNIQUE"
                    + " (caps2));";
    private static final String CREATE_CAPS_CACHE_INDEX_CAPS =
            "CREATE INDEX idx_caps ON caps_cache(caps);";
    private static final String CREATE_CAPS_CACHE_INDEX_CAPS2 =
            "CREATE INDEX idx_caps2 ON caps_cache(caps2);";

    private static final String CREATE_MESSAGE_TIME_INDEX =
            "CREATE INDEX message_time_index ON "
                    + Message.TABLENAME
                    + "("
                    + Message.TIME_SENT
                    + ")";
    private static final String CREATE_MESSAGE_CONVERSATION_INDEX =
            "CREATE INDEX message_conversation_index ON "
                    + Message.TABLENAME
                    + "("
                    + Message.CONVERSATION
                    + ")";
    private static final String CREATE_MESSAGE_DELETED_INDEX =
            "CREATE INDEX message_deleted_index ON "
                    + Message.TABLENAME
                    + "("
                    + Message.DELETED
                    + ")";
    private static final String CREATE_MESSAGE_RELATIVE_FILE_PATH_INDEX =
            "CREATE INDEX message_file_path_index ON "
                    + Message.TABLENAME
                    + "("
                    + Message.RELATIVE_FILE_PATH
                    + ")";
    private static final String CREATE_MESSAGE_TYPE_INDEX =
            "CREATE INDEX message_type_index ON " + Message.TABLENAME + "(" + Message.TYPE + ")";

    private static final String CREATE_MESSAGE_INDEX_TABLE =
            "CREATE VIRTUAL TABLE messages_index USING fts4"
                    + " (uuid,body,notindexed=\"uuid\",content=\""
                    + Message.TABLENAME
                    + "\",tokenize='unicode61')";
    private static final String CREATE_MESSAGE_INSERT_TRIGGER =
            "CREATE TRIGGER after_message_insert AFTER INSERT ON "
                    + Message.TABLENAME
                    + " BEGIN INSERT INTO messages_index(rowid,uuid,body)"
                    + " VALUES(NEW.rowid,NEW.uuid,NEW.body); END;";
    private static final String CREATE_MESSAGE_UPDATE_TRIGGER =
            "CREATE TRIGGER after_message_update UPDATE OF uuid,body ON "
                    + Message.TABLENAME
                    + " BEGIN UPDATE messages_index SET body=NEW.body,uuid=NEW.uuid WHERE"
                    + " rowid=OLD.rowid; END;";
    private static final String CREATE_MESSAGE_DELETE_TRIGGER =
            "CREATE TRIGGER after_message_delete AFTER DELETE ON "
                    + Message.TABLENAME
                    + " BEGIN DELETE FROM messages_index WHERE rowid=OLD.rowid; END;";
    private static final String COPY_PREEXISTING_ENTRIES =
            "INSERT INTO messages_index(messages_index) VALUES('rebuild');";

    private final Context context;

    private DatabaseBackend(Context context) {
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
        this.context = context.getApplicationContext();
    }

    public static boolean requiresMessageIndexRebuild() {
        return requiresMessageIndexRebuild;
    }

    public void rebuildMessagesIndex() {
        final SQLiteDatabase db = getWritableDatabase();
        final Stopwatch stopwatch = Stopwatch.createStarted();
        db.execSQL(COPY_PREEXISTING_ENTRIES);
        Log.d(Config.LOGTAG, "rebuilt message index in " + stopwatch.stop());
    }

    public static synchronized DatabaseBackend getInstance(Context context) {
        if (instance == null) {
            instance = new DatabaseBackend(context);
        }
        return instance;
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        db.execSQL("PRAGMA foreign_keys=ON");
        db.rawQuery("PRAGMA secure_delete=ON", null).close();
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL(
                "create table "
                        + Account.TABLENAME
                        + "("
                        + Account.UUID
                        + " TEXT PRIMARY KEY,"
                        + Account.USERNAME
                        + " TEXT,"
                        + Account.SERVER
                        + " TEXT,"
                        + Account.PASSWORD
                        + " TEXT,"
                        + Account.DISPLAY_NAME
                        + " TEXT, "
                        + Account.STATUS
                        + " TEXT,"
                        + Account.STATUS_MESSAGE
                        + " TEXT,"
                        + Account.ROSTERVERSION
                        + " TEXT,"
                        + Account.OPTIONS
                        + " NUMBER, "
                        + Account.AVATAR
                        + " TEXT, "
                        + Account.KEYS
                        + " TEXT, "
                        + Account.HOSTNAME
                        + " TEXT, "
                        + Account.RESOURCE
                        + " TEXT,"
                        + Account.PINNED_MECHANISM
                        + " TEXT,"
                        + Account.PINNED_CHANNEL_BINDING
                        + " TEXT,"
                        + Account.FAST_MECHANISM
                        + " TEXT,"
                        + Account.FAST_TOKEN
                        + " TEXT,"
                        + Account.PORT
                        + " NUMBER DEFAULT 5222)");
        db.execSQL(
                "create table "
                        + Conversation.TABLENAME
                        + " ("
                        + Conversation.UUID
                        + " TEXT PRIMARY KEY, "
                        + Conversation.NAME
                        + " TEXT, "
                        + Conversation.CONTACT
                        + " TEXT, "
                        + Conversation.ACCOUNT
                        + " TEXT, "
                        + Conversation.CONTACTJID
                        + " TEXT, "
                        + Conversation.CREATED
                        + " NUMBER, "
                        + Conversation.STATUS
                        + " NUMBER, "
                        + Conversation.MODE
                        + " NUMBER, "
                        + Conversation.ATTRIBUTES
                        + " TEXT, FOREIGN KEY("
                        + Conversation.ACCOUNT
                        + ") REFERENCES "
                        + Account.TABLENAME
                        + "("
                        + Account.UUID
                        + ") ON DELETE CASCADE);");
        db.execSQL(
                "create table "
                        + Message.TABLENAME
                        + "( "
                        + Message.UUID
                        + " TEXT PRIMARY KEY, "
                        + Message.CONVERSATION
                        + " TEXT, "
                        + Message.TIME_SENT
                        + " NUMBER, "
                        + Message.COUNTERPART
                        + " TEXT, "
                        + Message.TRUE_COUNTERPART
                        + " TEXT,"
                        + Message.BODY
                        + " TEXT, "
                        + Message.ENCRYPTION
                        + " NUMBER, "
                        + Message.STATUS
                        + " NUMBER,"
                        + Message.TYPE
                        + " NUMBER, "
                        + Message.RELATIVE_FILE_PATH
                        + " TEXT, "
                        + Message.SHARED_STORAGE
                        + " BOOLEAN NOT NULL DEFAULT 1,"
                        + Message.SERVER_MSG_ID
                        + " TEXT, "
                        + Message.FINGERPRINT
                        + " TEXT, "
                        + Message.CARBON
                        + " INTEGER, "
                        + Message.EDITED
                        + " TEXT, "
                        + Message.READ
                        + " NUMBER DEFAULT 1, "
                        + Message.OOB
                        + " INTEGER, "
                        + Message.ERROR_MESSAGE
                        + " TEXT,"
                        + Message.READ_BY_MARKERS
                        + " TEXT,"
                        + Message.MARKABLE
                        + " NUMBER DEFAULT 0,"
                        + Message.DELETED
                        + " NUMBER DEFAULT 0,"
                        + Message.BODY_LANGUAGE
                        + " TEXT,"
                        + Message.OCCUPANT_ID
                        + " TEXT,"
                        + Message.REACTIONS
                        + " TEXT,"
                        + Message.OMEMO_DEVICE
                        + " NUMBER DEFAULT 0,"
                        + Message.OMEMO_TRUST
                        + " NUMBER DEFAULT 0,"
                        + Message.REMOTE_MSG_ID
                        + " TEXT, FOREIGN KEY("
                        + Message.CONVERSATION
                        + ") REFERENCES "
                        + Conversation.TABLENAME
                        + "("
                        + Conversation.UUID
                        + ") ON DELETE CASCADE);");
        db.execSQL(CREATE_MESSAGE_TIME_INDEX);
        db.execSQL(CREATE_MESSAGE_CONVERSATION_INDEX);
        db.execSQL(CREATE_MESSAGE_DELETED_INDEX);
        db.execSQL(CREATE_MESSAGE_RELATIVE_FILE_PATH_INDEX);
        db.execSQL(CREATE_MESSAGE_TYPE_INDEX);
        db.execSQL(CREATE_CONTACTS_STATEMENT);
        db.execSQL(CREATE_PRESENCE_TEMPLATES_STATEMENT);
        db.execSQL(CREATE_MESSAGE_INDEX_TABLE);
        db.execSQL(CREATE_MESSAGE_INSERT_TRIGGER);
        db.execSQL(CREATE_MESSAGE_UPDATE_TRIGGER);
        db.execSQL(CREATE_MESSAGE_DELETE_TRIGGER);
        db.execSQL(CREATE_CAPS_CACHE_TABLE);
        db.execSQL(CREATE_CAPS_CACHE_INDEX_CAPS);
        db.execSQL(CREATE_CAPS_CACHE_INDEX_CAPS2);
        db.execSQL(CREATE_INVITES_STATEMENT);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2 && newVersion >= 2) {
            db.execSQL(
                    "update "
                            + Account.TABLENAME
                            + " set "
                            + Account.OPTIONS
                            + " = "
                            + Account.OPTIONS
                            + " | 8");
        }
        if (oldVersion < 3 && newVersion >= 3) {
            db.execSQL(
                    "ALTER TABLE " + Message.TABLENAME + " ADD COLUMN " + Message.TYPE + " NUMBER");
        }
        if (oldVersion < 5 && newVersion >= 5) {
            db.execSQL("DROP TABLE " + Contact.TABLENAME);
            db.execSQL(CREATE_CONTACTS_STATEMENT);
            db.execSQL("UPDATE " + Account.TABLENAME + " SET " + Account.ROSTERVERSION + " = NULL");
        }
        if (oldVersion < 6 && newVersion >= 6) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.TRUE_COUNTERPART
                            + " TEXT");
        }
        if (oldVersion < 7 && newVersion >= 7) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.REMOTE_MSG_ID
                            + " TEXT");
            db.execSQL(
                    "ALTER TABLE " + Contact.TABLENAME + " ADD COLUMN " + Contact.AVATAR + " TEXT");
            db.execSQL(
                    "ALTER TABLE " + Account.TABLENAME + " ADD COLUMN " + Account.AVATAR + " TEXT");
        }
        if (oldVersion < 8 && newVersion >= 8) {
            db.execSQL(
                    "ALTER TABLE "
                            + Conversation.TABLENAME
                            + " ADD COLUMN "
                            + Conversation.ATTRIBUTES
                            + " TEXT");
        }
        if (oldVersion < 9 && newVersion >= 9) {
            db.execSQL(
                    "ALTER TABLE "
                            + Contact.TABLENAME
                            + " ADD COLUMN "
                            + Contact.LAST_TIME
                            + " NUMBER");
            db.execSQL(
                    "ALTER TABLE "
                            + Contact.TABLENAME
                            + " ADD COLUMN "
                            + Contact.LAST_PRESENCE
                            + " TEXT");
        }
        if (oldVersion < 10 && newVersion >= 10) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.RELATIVE_FILE_PATH
                            + " TEXT");
        }
        if (oldVersion < 11 && newVersion >= 11) {
            db.execSQL(
                    "ALTER TABLE " + Contact.TABLENAME + " ADD COLUMN " + Contact.GROUPS + " TEXT");
            db.execSQL("delete from " + Contact.TABLENAME);
            db.execSQL("update " + Account.TABLENAME + " set " + Account.ROSTERVERSION + " = NULL");
        }
        if (oldVersion < 12 && newVersion >= 12) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.SERVER_MSG_ID
                            + " TEXT");
        }
        if (oldVersion < 13 && newVersion >= 13) {
            db.execSQL("delete from " + Contact.TABLENAME);
            db.execSQL("update " + Account.TABLENAME + " set " + Account.ROSTERVERSION + " = NULL");
        }
        if (oldVersion < 14 && newVersion >= 14) {
            canonicalizeJids(db);
        }
        if (oldVersion < 15 && newVersion >= 15) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.FINGERPRINT
                            + " TEXT");
        }
        if (oldVersion < 16 && newVersion >= 16) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.CARBON
                            + " INTEGER");
        }
        if (oldVersion < 19 && newVersion >= 19) {
            db.execSQL(
                    "ALTER TABLE "
                            + Account.TABLENAME
                            + " ADD COLUMN "
                            + Account.DISPLAY_NAME
                            + " TEXT");
        }
        if (oldVersion < 20 && newVersion >= 20) {
            db.execSQL(
                    "ALTER TABLE "
                            + Account.TABLENAME
                            + " ADD COLUMN "
                            + Account.HOSTNAME
                            + " TEXT");
            db.execSQL(
                    "ALTER TABLE "
                            + Account.TABLENAME
                            + " ADD COLUMN "
                            + Account.PORT
                            + " NUMBER DEFAULT 5222");
        }
        if (oldVersion < 26 && newVersion >= 26) {
            db.execSQL(
                    "ALTER TABLE " + Account.TABLENAME + " ADD COLUMN " + Account.STATUS + " TEXT");
            db.execSQL(
                    "ALTER TABLE "
                            + Account.TABLENAME
                            + " ADD COLUMN "
                            + Account.STATUS_MESSAGE
                            + " TEXT");
        }
        if (oldVersion < 40 && newVersion >= 40) {
            db.execSQL(
                    "ALTER TABLE "
                            + Account.TABLENAME
                            + " ADD COLUMN "
                            + Account.RESOURCE
                            + " TEXT");
        }
        if (oldVersion < 18 && newVersion >= 18) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.READ
                            + " NUMBER DEFAULT 1");
        }

        if (oldVersion < 21 && newVersion >= 21) {
            final var accounts = getAccounts(db);
            for (final var account : accounts) {
                account.resetPgp();
                db.update(
                        Account.TABLENAME,
                        account.getContentValues(),
                        Account.UUID + "=?",
                        new String[] {account.getUuid()});
            }
        }


        if (oldVersion < 24 && newVersion >= 24) {
            db.execSQL(
                    "ALTER TABLE " + Message.TABLENAME + " ADD COLUMN " + Message.EDITED + " TEXT");
        }

        if (oldVersion < 25 && newVersion >= 25) {
            db.execSQL(
                    "ALTER TABLE " + Message.TABLENAME + " ADD COLUMN " + Message.OOB + " INTEGER");
        }

        if (oldVersion < 26 && newVersion >= 26) {
            db.execSQL(CREATE_PRESENCE_TEMPLATES_STATEMENT);
        }

        if (oldVersion < 28 && newVersion >= 28) {
            canonicalizeJids(db);
        }

        if (oldVersion < 29 && newVersion >= 29) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.ERROR_MESSAGE
                            + " TEXT");
        }

        if (oldVersion < 34 && newVersion >= 34) {
            db.execSQL(CREATE_MESSAGE_TIME_INDEX);

            final File oldPicturesDirectory =
                    new File(
                            Environment.getExternalStoragePublicDirectory(
                                            Environment.DIRECTORY_PICTURES)
                                    + "/Conversations/");
            final File oldFilesDirectory =
                    new File(Environment.getExternalStorageDirectory() + "/Conversations/");
            final File newFilesDirectory =
                    new File(
                            Environment.getExternalStorageDirectory()
                                    + "/Conversations/Media/Conversations Files/");
            final File newVideosDirectory =
                    new File(
                            Environment.getExternalStorageDirectory()
                                    + "/Conversations/Media/Conversations Videos/");
            if (oldPicturesDirectory.exists() && oldPicturesDirectory.isDirectory()) {
                final File newPicturesDirectory =
                        new File(
                                Environment.getExternalStorageDirectory()
                                        + "/Conversations/Media/Conversations Images/");
                newPicturesDirectory.getParentFile().mkdirs();
                if (oldPicturesDirectory.renameTo(newPicturesDirectory)) {
                    Log.d(
                            Config.LOGTAG,
                            "moved "
                                    + oldPicturesDirectory.getAbsolutePath()
                                    + " to "
                                    + newPicturesDirectory.getAbsolutePath());
                }
            }
            if (oldFilesDirectory.exists() && oldFilesDirectory.isDirectory()) {
                newFilesDirectory.mkdirs();
                newVideosDirectory.mkdirs();
                final File[] files = oldFilesDirectory.listFiles();
                if (files == null) {
                    return;
                }
                for (File file : files) {
                    if (file.getName().equals(".nomedia")) {
                        if (file.delete()) {
                            Log.d(
                                    Config.LOGTAG,
                                    "deleted nomedia file in "
                                            + oldFilesDirectory.getAbsolutePath());
                        }
                    } else if (file.isFile()) {
                        final String name = file.getName();
                        boolean isVideo = false;
                        int start = name.lastIndexOf('.') + 1;
                        if (start < name.length()) {
                            String mime =
                                    MimeUtils.guessMimeTypeFromExtension(name.substring(start));
                            isVideo = mime != null && mime.startsWith("video/");
                        }
                        File dst =
                                new File(
                                        (isVideo ? newVideosDirectory : newFilesDirectory)
                                                        .getAbsolutePath()
                                                + "/"
                                                + file.getName());
                        if (file.renameTo(dst)) {
                            Log.d(Config.LOGTAG, "moved " + file + " to " + dst);
                        }
                    }
                }
            }
        }
        if (oldVersion < 35 && newVersion >= 35) {
            db.execSQL(CREATE_MESSAGE_CONVERSATION_INDEX);
        }
        if (oldVersion < 36 && newVersion >= 36) {
            List<Account> accounts = getAccounts(db);
            for (Account account : accounts) {
                account.setOption(Account.OPTION_REQUIRES_ACCESS_MODE_CHANGE, true);
                account.setOption(Account.OPTION_LOGGED_IN_SUCCESSFULLY, false);
                db.update(
                        Account.TABLENAME,
                        account.getContentValues(),
                        Account.UUID + "=?",
                        new String[] {account.getUuid()});
            }
        }

        if (oldVersion < 37 && newVersion >= 37) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.READ_BY_MARKERS
                            + " TEXT");
        }

        if (oldVersion < 38 && newVersion >= 38) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.MARKABLE
                            + " NUMBER DEFAULT 0");
        }

        if (oldVersion < 44 && newVersion >= 44) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.DELETED
                            + " NUMBER DEFAULT 0");
            db.execSQL(CREATE_MESSAGE_DELETED_INDEX);
            db.execSQL(CREATE_MESSAGE_RELATIVE_FILE_PATH_INDEX);
            db.execSQL(CREATE_MESSAGE_TYPE_INDEX);
        }

        if (oldVersion < 45 && newVersion >= 45) {
            db.execSQL("ALTER TABLE " + Message.TABLENAME + " ADD COLUMN " + Message.BODY_LANGUAGE);
        }

        if (oldVersion < 46 && newVersion >= 46) {
            final long start = SystemClock.elapsedRealtime();
            db.rawQuery("PRAGMA secure_delete = FALSE", null).close();
            db.execSQL("update " + Message.TABLENAME + " set " + Message.EDITED + "=NULL");
            db.rawQuery("PRAGMA secure_delete=ON", null).close();
            final long diff = SystemClock.elapsedRealtime() - start;
            Log.d(Config.LOGTAG, "deleted old edit information in " + diff + "ms");
        }
        if (oldVersion < 47 && newVersion >= 47) {
            db.execSQL(
                    "ALTER TABLE "
                            + Contact.TABLENAME
                            + " ADD COLUMN "
                            + Contact.PRESENCE_NAME
                            + " TEXT");
        }
        if (oldVersion < 48 && newVersion >= 48) {
            db.execSQL(
                    "ALTER TABLE "
                            + Contact.TABLENAME
                            + " ADD COLUMN "
                            + Contact.RTP_CAPABILITY
                            + " TEXT");
        }
        if (oldVersion < 49 && newVersion >= 49) {
            db.beginTransaction();
            db.execSQL("DROP TRIGGER IF EXISTS after_message_insert;");
            db.execSQL("DROP TRIGGER IF EXISTS after_message_update;");
            db.execSQL("DROP TRIGGER IF EXISTS after_message_delete;");
            db.execSQL("DROP TABLE IF EXISTS messages_index;");
            db.execSQL("DROP TABLE IF EXISTS messages_index_docsize;");
            db.execSQL("DROP TABLE IF EXISTS messages_index_segdir;");
            db.execSQL("DROP TABLE IF EXISTS messages_index_segments;");
            db.execSQL("DROP TABLE IF EXISTS messages_index_stat;");
            db.execSQL(CREATE_MESSAGE_INDEX_TABLE);
            db.execSQL(CREATE_MESSAGE_INSERT_TRIGGER);
            db.execSQL(CREATE_MESSAGE_UPDATE_TRIGGER);
            db.execSQL(CREATE_MESSAGE_DELETE_TRIGGER);
            db.setTransactionSuccessful();
            db.endTransaction();
            requiresMessageIndexRebuild = true;
        }
        if (oldVersion < 50 && newVersion >= 50) {
            db.execSQL(
                    "ALTER TABLE "
                            + Account.TABLENAME
                            + " ADD COLUMN "
                            + Account.PINNED_MECHANISM
                            + " TEXT");
            db.execSQL(
                    "ALTER TABLE "
                            + Account.TABLENAME
                            + " ADD COLUMN "
                            + Account.PINNED_CHANNEL_BINDING
                            + " TEXT");
        }
        if (oldVersion < 51 && newVersion >= 51) {
            db.execSQL(
                    "ALTER TABLE "
                            + Account.TABLENAME
                            + " ADD COLUMN "
                            + Account.FAST_MECHANISM
                            + " TEXT");
            db.execSQL(
                    "ALTER TABLE "
                            + Account.TABLENAME
                            + " ADD COLUMN "
                            + Account.FAST_TOKEN
                            + " TEXT");
        }
        if (oldVersion < 52 && newVersion >= 52) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.OCCUPANT_ID
                            + " TEXT");
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.REACTIONS
                            + " TEXT");
        }
        if (oldVersion < 53 && newVersion >= 53) {
            try (final Cursor cursor =
                    db.query(
                            Account.TABLENAME,
                            new String[] {Account.UUID, Account.USERNAME},
                            null,
                            null,
                            null,
                            null,
                            null)) {
                while (cursor != null && cursor.moveToNext()) {
                    final var uuid = cursor.getString(0);
                    final var username = cursor.getString(1);
                    final Localpart localpart;
                    try {
                        localpart = Localpart.fromUnescaped(username);
                    } catch (final XmppStringprepException e) {
                        Log.d(Config.LOGTAG, "unable to parse jid");
                        continue;
                    }
                    final var contentValues = new ContentValues();
                    contentValues.putNull(Account.ROSTERVERSION);
                    contentValues.put(Account.USERNAME, localpart.toString());
                    db.update(
                            Account.TABLENAME,
                            contentValues,
                            Account.UUID + "=?",
                            new String[] {uuid});
                }
            }
        }
        if (oldVersion < 54 && newVersion >= 54) {
            db.execSQL("DROP TABLE discovery_results");
            db.execSQL(CREATE_CAPS_CACHE_TABLE);
            db.execSQL(CREATE_CAPS_CACHE_INDEX_CAPS);
            db.execSQL(CREATE_CAPS_CACHE_INDEX_CAPS2);
        }
        if (oldVersion < 55 && newVersion >= 55) {
            db.execSQL(
                    "ALTER TABLE "
                            + Message.TABLENAME
                            + " ADD COLUMN "
                            + Message.SHARED_STORAGE
                            + " BOOLEAN NOT NULL DEFAULT 1");
        }
        if (oldVersion < 56 && newVersion >= 56) {
            for (final String table :
                    new String[] {"sessions", "prekeys", "signed_prekeys", "identities"}) {
                db.execSQL("DROP TABLE IF EXISTS " + table);
            }
            for (final String column : new String[] {Message.OMEMO_DEVICE, Message.OMEMO_TRUST}) {
                db.execSQL(
                        "ALTER TABLE "
                                + Message.TABLENAME
                                + " ADD COLUMN "
                                + column
                                + " NUMBER DEFAULT 0");
            }
        }
        if (oldVersion < 57 && newVersion >= 57) {
            db.execSQL(CREATE_INVITES_STATEMENT);
        }
        if (oldVersion == 57 && newVersion >= 58) {
            db.execSQL(
                    "ALTER TABLE "
                            + RoomInvite.TABLENAME
                            + " ADD COLUMN "
                            + RoomInvite.KIND
                            + " TEXT NOT NULL DEFAULT '"
                            + RoomInvite.KIND_ROOM
                            + "'");
        }
    }

    private void canonicalizeJids(SQLiteDatabase db) {

        Cursor cursor = db.rawQuery("select * from " + Conversation.TABLENAME, new String[0]);
        while (cursor.moveToNext()) {
            String newJid;
            try {
                newJid =
                        Jid.of(
                                        cursor.getString(
                                                cursor.getColumnIndexOrThrow(
                                                        Conversation.CONTACTJID)))
                                .toString();
            } catch (final IllegalArgumentException e) {
                Log.e(
                        Config.LOGTAG,
                        "Failed to migrate Conversation CONTACTJID "
                                + cursor.getString(
                                        cursor.getColumnIndexOrThrow(Conversation.CONTACTJID))
                                + ". Skipping...",
                        e);
                continue;
            }

            final String[] updateArgs = {
                newJid, cursor.getString(cursor.getColumnIndexOrThrow(Conversation.UUID)),
            };
            db.execSQL(
                    "update "
                            + Conversation.TABLENAME
                            + " set "
                            + Conversation.CONTACTJID
                            + " = ? "
                            + " where "
                            + Conversation.UUID
                            + " = ?",
                    updateArgs);
        }
        cursor.close();

        cursor = db.rawQuery("select * from " + Contact.TABLENAME, new String[0]);
        while (cursor.moveToNext()) {
            String newJid;
            try {
                newJid =
                        Jid.of(cursor.getString(cursor.getColumnIndexOrThrow(Contact.JID)))
                                .toString();
            } catch (final IllegalArgumentException e) {
                Log.e(
                        Config.LOGTAG,
                        "Failed to migrate Contact JID "
                                + cursor.getString(cursor.getColumnIndexOrThrow(Contact.JID))
                                + ":  Skipping...",
                        e);
                continue;
            }

            final String[] updateArgs = {
                newJid,
                cursor.getString(cursor.getColumnIndexOrThrow(Contact.ACCOUNT)),
                cursor.getString(cursor.getColumnIndexOrThrow(Contact.JID)),
            };
            db.execSQL(
                    "update "
                            + Contact.TABLENAME
                            + " set "
                            + Contact.JID
                            + " = ? "
                            + " where "
                            + Contact.ACCOUNT
                            + " = ? "
                            + " AND "
                            + Contact.JID
                            + " = ?",
                    updateArgs);
        }
        cursor.close();

        cursor = db.rawQuery("select * from " + Account.TABLENAME, new String[0]);
        while (cursor.moveToNext()) {
            String newServer;
            try {
                newServer =
                        Jid.of(
                                        cursor.getString(
                                                cursor.getColumnIndexOrThrow(Account.USERNAME)),
                                        cursor.getString(
                                                cursor.getColumnIndexOrThrow(Account.SERVER)),
                                        null)
                                .getDomain()
                                .toString();
            } catch (final IllegalArgumentException e) {
                Log.e(
                        Config.LOGTAG,
                        "Failed to migrate Account SERVER "
                                + cursor.getString(cursor.getColumnIndexOrThrow(Account.SERVER))
                                + ". Skipping...",
                        e);
                continue;
            }

            String[] updateArgs = {
                newServer, cursor.getString(cursor.getColumnIndexOrThrow(Account.UUID)),
            };
            db.execSQL(
                    "update "
                            + Account.TABLENAME
                            + " set "
                            + Account.SERVER
                            + " = ? "
                            + " where "
                            + Account.UUID
                            + " = ?",
                    updateArgs);
        }
        cursor.close();
    }

    public void createConversation(Conversation conversation) {
        SQLiteDatabase db = this.getWritableDatabase();
        db.insert(Conversation.TABLENAME, null, conversation.getContentValues());
    }

    public void createMessage(Message message) {
        SQLiteDatabase db = this.getWritableDatabase();
        db.insert(Message.TABLENAME, null, message.getContentValues());
    }

    public void createAccount(Account account) {
        SQLiteDatabase db = this.getWritableDatabase();
        db.insert(Account.TABLENAME, null, account.getContentValues());
    }

    public void insertPresenceTemplate(PresenceTemplate template) {
        SQLiteDatabase db = this.getWritableDatabase();
        String whereToDelete = PresenceTemplate.MESSAGE + "=?";
        String[] whereToDeleteArgs = {template.getStatusMessage()};
        db.delete(PresenceTemplate.TABELNAME, whereToDelete, whereToDeleteArgs);
        db.delete(
                PresenceTemplate.TABELNAME,
                PresenceTemplate.UUID
                        + " not in (select "
                        + PresenceTemplate.UUID
                        + " from "
                        + PresenceTemplate.TABELNAME
                        + " order by "
                        + PresenceTemplate.LAST_USED
                        + " desc limit 9)",
                null);
        db.insert(PresenceTemplate.TABELNAME, null, template.getContentValues());
    }

    public List<PresenceTemplate> getPresenceTemplates() {
        ArrayList<PresenceTemplate> templates = new ArrayList<>();
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor =
                db.query(
                        PresenceTemplate.TABELNAME,
                        null,
                        null,
                        null,
                        null,
                        null,
                        PresenceTemplate.LAST_USED + " desc");
        while (cursor.moveToNext()) {
            templates.add(PresenceTemplate.fromCursor(cursor));
        }
        cursor.close();
        return templates;
    }

    public void insertInvite(final RoomInvite invite) {
        getWritableDatabase().insert(RoomInvite.TABLENAME, null, invite.getContentValues());
    }

    public void updateInvite(final RoomInvite invite) {
        final String[] args = {invite.getUuid()};
        getWritableDatabase()
                .update(
                        RoomInvite.TABLENAME,
                        invite.getContentValues(),
                        RoomInvite.UUID + "=?",
                        args);
    }

    public List<RoomInvite> getInvites(final Account account) {
        final List<RoomInvite> invites = new ArrayList<>();
        final String[] args = {account.getUuid()};
        try (final Cursor cursor =
                getReadableDatabase()
                        .query(
                                RoomInvite.TABLENAME,
                                null,
                                RoomInvite.ACCOUNT + "=?",
                                args,
                                null,
                                null,
                                RoomInvite.RECEIVED + " desc")) {
            while (cursor.moveToNext()) {
                invites.add(RoomInvite.fromCursor(cursor));
            }
        }
        return invites;
    }

    public RoomInvite findInvite(final String uuid) {
        final String[] args = {uuid};
        try (final Cursor cursor =
                getReadableDatabase()
                        .query(
                                RoomInvite.TABLENAME,
                                null,
                                RoomInvite.UUID + "=?",
                                args,
                                null,
                                null,
                                null)) {
            return cursor.moveToFirst() ? RoomInvite.fromCursor(cursor) : null;
        }
    }

    public RoomInvite findOpenInvite(final Account account, final Jid room, final Jid inviter) {
        final String[] args = {account.getUuid(), room.toString(), RoomInvite.STATE_OPEN};
        try (final Cursor cursor =
                getReadableDatabase()
                        .query(
                                RoomInvite.TABLENAME,
                                null,
                                RoomInvite.ACCOUNT
                                        + "=? and "
                                        + RoomInvite.ROOM
                                        + "=? and "
                                        + RoomInvite.STATE
                                        + "=?",
                                args,
                                null,
                                null,
                                null)) {
            while (cursor.moveToNext()) {
                final RoomInvite invite = RoomInvite.fromCursor(cursor);
                if (invite.getInviter().asBareJid().equals(inviter.asBareJid())) {
                    return invite;
                }
            }
            return null;
        }
    }

    public RoomInvite findOpenContactInvite(final Account account, final Jid from) {
        final String[] args = {
            account.getUuid(),
            RoomInvite.KIND_CONTACT,
            RoomInvite.STATE_OPEN,
            from.asBareJid().toString()
        };
        try (final Cursor cursor =
                getReadableDatabase()
                        .query(
                                RoomInvite.TABLENAME,
                                null,
                                RoomInvite.ACCOUNT
                                        + "=? and "
                                        + RoomInvite.KIND
                                        + "=? and "
                                        + RoomInvite.STATE
                                        + "=? and "
                                        + RoomInvite.INVITER
                                        + "=?",
                                args,
                                null,
                                null,
                                null)) {
            return cursor.moveToFirst() ? RoomInvite.fromCursor(cursor) : null;
        }
    }

    public CopyOnWriteArrayList<Conversation> getConversations(int status) {
        CopyOnWriteArrayList<Conversation> list = new CopyOnWriteArrayList<>();
        SQLiteDatabase db = this.getReadableDatabase();
        String[] selectionArgs = {Integer.toString(status)};
        Cursor cursor =
                db.rawQuery(
                        "select * from "
                                + Conversation.TABLENAME
                                + " where "
                                + Conversation.STATUS
                                + " = ? and "
                                + Conversation.CONTACTJID
                                + " is not null order by "
                                + Conversation.CREATED
                                + " desc",
                        selectionArgs);
        while (cursor.moveToNext()) {
            final Conversation conversation = Conversation.fromCursor(cursor);
            if (conversation.getAddress() instanceof Jid.Invalid) {
                continue;
            }
            list.add(conversation);
        }
        cursor.close();
        return list;
    }

    public ArrayList<Message> getMessages(Conversation conversations, int limit) {
        return getMessages(conversations, limit, -1);
    }

    public ArrayList<Message> getMessages(Conversation conversation, int limit, long timestamp) {
        ArrayList<Message> list = new ArrayList<>();
        SQLiteDatabase db = this.getReadableDatabase();
        Cursor cursor;
        if (timestamp == -1) {
            String[] selectionArgs = {conversation.getUuid()};
            cursor =
                    db.query(
                            Message.TABLENAME,
                            null,
                            Message.CONVERSATION + "=?",
                            selectionArgs,
                            null,
                            null,
                            Message.TIME_SENT + " DESC",
                            String.valueOf(limit));
        } else {
            final int tied = conversation.countMessagesAt(timestamp);
            String[] selectionArgs = {conversation.getUuid(), Long.toString(timestamp)};
            cursor =
                    db.query(
                            Message.TABLENAME,
                            null,
                            Message.CONVERSATION + "=? and " + Message.TIME_SENT + "<=?",
                            selectionArgs,
                            null,
                            null,
                            Message.TIME_SENT + " DESC",
                            String.valueOf(limit + tied));
        }
        CursorUtils.upgradeCursorWindowSize(cursor);
        while (cursor.moveToNext()) {
            try {
                final Message message = Message.fromCursor(context, cursor, conversation);
                if (timestamp != -1
                        && message.getTimeSent() == timestamp
                        && conversation.findMessageWithUuid(message.getUuid()) != null) {
                    continue;
                }
                list.add(0, message);
            } catch (final Exception e) {
                Log.e(Config.LOGTAG, "unable to restore message", e);
            }
        }
        cursor.close();
        return list;
    }

    public Cursor getMessageSearchCursor(final List<String> term, final String uuid) {
        final SQLiteDatabase db = this.getReadableDatabase();
        final StringBuilder SQL = new StringBuilder();
        final String[] selectionArgs;
        SQL.append(
                "SELECT "
                        + Message.TABLENAME
                        + ".*,"
                        + Conversation.TABLENAME
                        + "."
                        + Conversation.CONTACTJID
                        + ","
                        + Conversation.TABLENAME
                        + "."
                        + Conversation.ACCOUNT
                        + ","
                        + Conversation.TABLENAME
                        + "."
                        + Conversation.MODE
                        + " FROM "
                        + Message.TABLENAME
                        + " JOIN "
                        + Conversation.TABLENAME
                        + " ON "
                        + Message.TABLENAME
                        + "."
                        + Message.CONVERSATION
                        + "="
                        + Conversation.TABLENAME
                        + "."
                        + Conversation.UUID
                        + " JOIN messages_index ON messages_index.rowid=messages.rowid WHERE "
                        + Message.ENCRYPTION
                        + " NOT IN("
                        + Message.ENCRYPTION_AXOLOTL_NOT_FOR_THIS_DEVICE
                        + ","
                        + Message.ENCRYPTION_PGP
                        + ","
                        + Message.ENCRYPTION_DECRYPTION_FAILED
                        + ","
                        + Message.ENCRYPTION_AXOLOTL_FAILED
                        + ") AND "
                        + Message.TYPE
                        + " IN("
                        + Message.TYPE_TEXT
                        + ","
                        + Message.TYPE_PRIVATE
                        + ") AND messages_index.body MATCH ?");
        if (uuid == null) {
            selectionArgs = new String[] {FtsUtils.toMatchString(term)};
        } else {
            selectionArgs = new String[] {FtsUtils.toMatchString(term), uuid};
            SQL.append(" AND " + Conversation.TABLENAME + '.' + Conversation.UUID + "=?");
        }
        SQL.append(" ORDER BY " + Message.TIME_SENT + " DESC limit " + Config.MAX_SEARCH_RESULTS);
        return db.rawQuery(SQL.toString(), selectionArgs);
    }

    public List<String> markFileAsDeleted(final File file) {
        final var uuids = getMessagesWithFile(file);
        markFileAsDeleted(uuids);
        return uuids;
    }

    public List<String> getMessagesWithFile(final File file) {
        final var db = this.getReadableDatabase();
        final var selection = Message.RELATIVE_FILE_PATH + "=? and type in (1,2,5)";
        final var selectionArgs = new String[] {file.getAbsolutePath()};
        final var builder = new ImmutableList.Builder<String>();
        try (final var cursor =
                db.query(
                        Message.TABLENAME,
                        new String[] {Message.UUID},
                        selection,
                        selectionArgs,
                        null,
                        null,
                        null)) {
            while (cursor.moveToNext()) {
                builder.add(cursor.getString(0));
            }
        }
        return builder.build();
    }

    public ListenableFuture<List<String>> getMessagesWithFileFuture(final File file) {
        return Futures.submit(
                () -> getMessagesWithFile(file), XmppConnectionService.DATABASE_READER);
    }

    private void markFileAsDeleted(final List<String> uuids) {
        SQLiteDatabase db = this.getReadableDatabase();
        final ContentValues contentValues = new ContentValues();
        final String where = Message.UUID + "=?";
        contentValues.put(Message.DELETED, 1);
        db.beginTransaction();
        for (final String uuid : uuids) {
            db.update(Message.TABLENAME, contentValues, where, new String[] {uuid});
        }
        db.setTransactionSuccessful();
        db.endTransaction();
    }

    public void markFilesAsChanged(final List<FilePathInfo> files) {
        SQLiteDatabase db = this.getReadableDatabase();
        final String where = Message.UUID + "=?";
        db.beginTransaction();
        for (final var info : files) {
            final ContentValues contentValues = new ContentValues();
            contentValues.put(Message.DELETED, info.deleted ? 1 : 0);
            db.update(Message.TABLENAME, contentValues, where, new String[] {info.uuid.toString()});
        }
        db.setTransactionSuccessful();
        db.endTransaction();
    }

    public List<FilePathInfo> getFilePathInfo() {
        final var selection = "type in (1,2,5) and relativeFilePath is not null";
        return getFilePathInfoInternal(selection, null);
    }

    private List<FilePathInfo> getFilePathInfoInternal(
            final String selection, final String[] selectionArgs) {
        final var builder = new ImmutableList.Builder<FilePathInfo>();
        final var db = this.getReadableDatabase();
        try (final Cursor cursor =
                db.query(
                        Message.TABLENAME,
                        new String[] {Message.UUID, Message.RELATIVE_FILE_PATH, Message.DELETED},
                        selection,
                        selectionArgs,
                        null,
                        null,
                        null)) {
            while (cursor.moveToNext()) {
                builder.add(
                        new FilePathInfo(
                                cursor.getString(0), cursor.getString(1), cursor.getInt(2) > 0));
            }
        } catch (final Throwable throwable) {
            Log.e(Config.LOGTAG, "could not get file infos from database", throwable);
        }
        return builder.build();
    }

    public List<FilePath> getRelativeFilePaths(
            final String account, final Jid jid, final int limit) {
        final var db = this.getReadableDatabase();
        final String SQL =
                "select uuid,relativeFilePath from messages where type in (1,2,5) and deleted=0 and"
                    + " relativeFilePath is not null and conversationUuid=(select uuid from"
                    + " conversations where accountUuid=? and (contactJid=? or contactJid like ?))"
                    + " GROUP BY relativeFilePath ORDER BY timeSent desc";
        final String[] args = {account, jid.toString(), jid + "/%"};
        final var builder = new ImmutableList.Builder<FilePath>();
        try (final var cursor = db.rawQuery(SQL + (limit > 0 ? " limit " + limit : ""), args)) {
            while (cursor.moveToNext()) {
                builder.add(new FilePath(cursor.getString(0), cursor.getString(1)));
            }
        }
        return builder.build();
    }

    public Message getMessageWithServerMsgId(
            final Conversation conversation, final String messageId) {
        final var db = this.getReadableDatabase();
        final var sql = "select * from messages where conversationUuid=? and serverMsgId=? LIMIT 1";
        final String[] args = {conversation.getUuid(), messageId};
        final Message message;
        try (final Cursor cursor = db.rawQuery(sql, args)) {
            if (cursor.moveToFirst()) {
                message = Message.fromCursor(context, cursor, conversation);
            } else {
                message = null;
            }
        }
        return message;
    }

    public Message getMessageWithUuidOrRemoteId(
            final Conversation conversation, final String messageId) {
        final var db = this.getReadableDatabase();
        final var sql =
                "select * from messages where conversationUuid=? and (uuid=? OR remoteMsgId=?)"
                        + " LIMIT 1";
        final String[] args = {conversation.getUuid(), messageId, messageId};
        final Message message;
        try (final Cursor cursor = db.rawQuery(sql, args)) {
            if (cursor.moveToFirst()) {
                message = Message.fromCursor(context, cursor, conversation);
            } else {
                message = null;
            }
        }
        return message;
    }

    public List<Message> getMessagesWithUuidOrRemoteId(
            final Conversation conversation, final String messageId) {
        final var db = this.getReadableDatabase();
        final var sql =
                "select * from messages where conversationUuid=? and (uuid=? OR remoteMsgId=?)";
        final String[] args = {conversation.getUuid(), messageId, messageId};
        final List<Message> messages = new ArrayList<>();
        try (final Cursor cursor = db.rawQuery(sql, args)) {
            while (cursor.moveToNext()) {
                messages.add(Message.fromCursor(context, cursor, conversation));
            }
        }
        return messages;
    }

    private Message getMessageWithUuid(final Conversation conversation, final String uuid) {
        final var db = this.getReadableDatabase();
        final var sql = "select * from messages where conversationUuid=? and uuid=? LIMIT 1";
        final String[] args = {conversation.getUuid(), uuid};
        try (final Cursor cursor = db.rawQuery(sql, args)) {
            if (cursor.moveToFirst()) {
                return Message.fromCursor(context, cursor, conversation);
            }
        }
        throw new IllegalStateException("No message found with uuid");
    }

    public ListenableFuture<Message> getMessageWithUuidFuture(
            final Conversation conversation, final String uuid) {
        return Futures.submit(
                () -> getMessageWithUuid(conversation, uuid),
                XmppConnectionService.DATABASE_READER);
    }

    public Message getIndividualMessage(final String uuid) {
        final var db = this.getReadableDatabase();
        final String sql = "select * from messages where uuid=? LIMIT 1";
        final String[] args = {uuid};
        final Cursor cursor = db.rawQuery(sql, args);
        final Message message;
        if (cursor.moveToFirst()) {
            message = IndividualMessage.fromCursor(context, cursor, null);
        } else {
            message = null;
        }
        cursor.close();
        return message;
    }

    public void insertCapsCache(
            EntityCapabilities.EntityCapsHash caps,
            EntityCapabilities2.EntityCaps2Hash caps2,
            InfoQuery infoQuery) {
        try {
            final var contentValues = new ContentValues();
            contentValues.put("caps", caps.encoded());
            contentValues.put("caps2", caps2.encoded());
            contentValues.put("disco_info", StreamElementWriter.asString(infoQuery));
            getWritableDatabase()
                    .insertWithOnConflict(
                            "caps_cache", null, contentValues, SQLiteDatabase.CONFLICT_REPLACE);
        } catch (final IOException e) {
            Log.w(Config.LOGTAG, "could not write caps to cache", e);
        }
    }

    public InfoQuery getInfoQuery(final EntityCapabilities.Hash hash) {
        final String selection;
        final String[] args;
        if (hash instanceof EntityCapabilities.EntityCapsHash) {
            selection = "caps=?";
            args = new String[] {hash.encoded()};
        } else if (hash instanceof EntityCapabilities2.EntityCaps2Hash) {
            selection = "caps2=?";
            args = new String[] {hash.encoded()};
        } else {
            return null;
        }
        try (final Cursor cursor =
                getReadableDatabase()
                        .query(
                                "caps_cache",
                                new String[] {"disco_info"},
                                selection,
                                args,
                                null,
                                null,
                                null)) {
            if (cursor.moveToFirst()) {
                final var cached = cursor.getString(0);
                try {
                    return XmlElementReader.read(cached, InfoQuery.class);
                } catch (final IOException e) {
                    Log.e(Config.LOGTAG, "could not restore info query from cache", e);
                    return null;
                }
            } else {
                return null;
            }
        }
    }

    public static class FilePath {
        public final UUID uuid;
        public final String path;

        private FilePath(String uuid, String path) {
            this.uuid = UUID.fromString(uuid);
            this.path = path;
        }
    }

    public static class FilePathInfo extends FilePath {
        public boolean deleted;

        private FilePathInfo(String uuid, String path, boolean deleted) {
            super(uuid, path);
            this.deleted = deleted;
        }

        public boolean setDeleted(boolean deleted) {
            final boolean changed = deleted != this.deleted;
            this.deleted = deleted;
            return changed;
        }
    }

    public Conversation findConversation(final String uuid) {
        final var db = this.getReadableDatabase();
        final String[] selectionArgs = {uuid};
        try (final Cursor cursor =
                db.query(
                        Conversation.TABLENAME,
                        null,
                        Conversation.UUID + "=?",
                        selectionArgs,
                        null,
                        null,
                        null)) {
            if (cursor.getCount() == 0) {
                return null;
            }
            cursor.moveToFirst();
            final Conversation conversation = Conversation.fromCursor(cursor);
            if (conversation.getAddress() instanceof Jid.Invalid) {
                return null;
            }
            return conversation;
        }
    }

    public Conversation findConversation(final Account account, final Jid contactJid) {
        final SQLiteDatabase db = this.getReadableDatabase();
        final String[] selectionArgs = {
            account.getUuid(),
            contactJid.asBareJid().toString() + "/%",
            contactJid.asBareJid().toString()
        };
        try (final Cursor cursor =
                db.query(
                        Conversation.TABLENAME,
                        null,
                        Conversation.ACCOUNT
                                + "=? AND ("
                                + Conversation.CONTACTJID
                                + " like ? OR "
                                + Conversation.CONTACTJID
                                + "=?)",
                        selectionArgs,
                        null,
                        null,
                        null)) {
            if (cursor.getCount() == 0) {
                return null;
            }
            cursor.moveToFirst();
            final Conversation conversation = Conversation.fromCursor(cursor);
            if (conversation.getAddress() instanceof Jid.Invalid) {
                return null;
            }
            conversation.setAccount(account);
            return conversation;
        }
    }

    public String findConversationUuid(final Jid account, final Jid jid) {
        final SQLiteDatabase db = this.getReadableDatabase();
        final String[] selectionArgs = {
            account.getLocal(),
            account.getDomain().toString(),
            jid.asBareJid().toString() + "/%",
            jid.asBareJid().toString()
        };
        try (final Cursor cursor =
                db.rawQuery(
                        "SELECT conversations.uuid FROM conversations JOIN accounts ON"
                            + " conversations.accountUuid=accounts.uuid WHERE accounts.username=?"
                            + " AND accounts.server=? AND (contactJid=? OR contactJid LIKE ?)",
                        selectionArgs)) {
            if (cursor.getCount() == 0) {
                return null;
            }
            cursor.moveToFirst();
            return cursor.getString(0);
        }
    }

    public void updateConversation(final Conversation conversation) {
        final SQLiteDatabase db = this.getWritableDatabase();
        final String[] args = {conversation.getUuid()};
        db.update(
                Conversation.TABLENAME,
                conversation.getContentValues(),
                Conversation.UUID + "=?",
                args);
    }

    public List<Account> getAccounts() {
        SQLiteDatabase db = this.getReadableDatabase();
        return getAccounts(db);
    }

    public Collection<Jid> getAccountAddresses() {
        return AccountWithOptions.getAddresses(getAccountWithOptions());
    }

    public Set<AccountWithOptions> getAccountWithOptions() {
        final SQLiteDatabase db = this.getReadableDatabase();
        final var addresses = new ImmutableSet.Builder<AccountWithOptions>();
        final String[] columns = new String[] {Account.USERNAME, Account.SERVER, Account.OPTIONS};
        try (final Cursor cursor =
                db.query(Account.TABLENAME, columns, null, null, null, null, null)) {
            while (cursor.moveToNext()) {
                final var address = Jid.of(cursor.getString(0), cursor.getString(1), null);
                addresses.add(new AccountWithOptions(address, cursor.getInt(2)));
            }
        } catch (final Exception e) {
            return Collections.emptySet();
        }
        return addresses.build();
    }

    private List<Account> getAccounts(final SQLiteDatabase db) {
        final List<Account> list = new ArrayList<>();
        try (final Cursor cursor =
                db.query(Account.TABLENAME, null, null, null, null, null, null)) {
            while (cursor.moveToNext()) {
                list.add(Account.fromCursor(cursor));
            }
        }
        return list;
    }

    public boolean updateAccount(final Account account) {
        final var db = this.getWritableDatabase();
        final String[] args = {account.getUuid()};
        final int rows =
                db.update(Account.TABLENAME, account.getContentValues(), Account.UUID + "=?", args);
        return rows == 1;
    }

    public boolean deleteAccount(final Account account) {
        final var db = this.getWritableDatabase();
        final String[] args = {account.getUuid()};
        final int rows = db.delete(Account.TABLENAME, Account.UUID + "=?", args);
        return rows == 1;
    }

    public boolean updateMessage(final Message message, final boolean includeBody) {
        final var db = this.getWritableDatabase();
        final String[] args = {message.getUuid()};
        final var contentValues = message.getContentValues();
        contentValues.remove(Message.UUID);
        if (!includeBody) {
            contentValues.remove(Message.BODY);
        }
        final int rows = db.update(Message.TABLENAME, contentValues, Message.UUID + "=?", args);
        return rows == 1;
    }

    public boolean updateMessage(final Message message, final String uuid) {
        final var db = this.getWritableDatabase();
        final String[] args = {uuid};
        final int rows =
                db.update(Message.TABLENAME, message.getContentValues(), Message.UUID + "=?", args);
        return rows == 1;
    }

    public boolean deleteMessage(String uuid) {
        final var db = this.getWritableDatabase();
        final String[] args = {uuid};
        final int rows = db.delete(Message.TABLENAME, Account.UUID + "=?", args);
        return rows == 1;
    }

    public Map<Jid, Contact> readRoster(final Account account) {
        final var builder = new ImmutableMap.Builder<Jid, Contact>();
        final SQLiteDatabase db = this.getReadableDatabase();
        final String[] args = {account.getUuid()};
        try (final Cursor cursor =
                db.query(Contact.TABLENAME, null, Contact.ACCOUNT + "=?", args, null, null, null)) {
            while (cursor.moveToNext()) {
                final var contact = Contact.fromCursor(cursor);
                if (contact != null) {
                    contact.setAccount(account);
                    builder.put(contact.getAddress(), contact);
                }
            }
        }
        return builder.buildKeepingLast();
    }

    public void writeRoster(final Account account, final List<Contact> contacts) {
        final long start = SystemClock.elapsedRealtime();
        final SQLiteDatabase db = this.getWritableDatabase();
        db.beginTransaction();
        for (final Contact contact : contacts) {
            if (contact.getOption(Contact.Options.IN_ROSTER)
                    || contact.hasAvatarOrPresenceName()
                    || contact.getOption(Contact.Options.SYNCED_VIA_OTHER)) {
                db.insert(Contact.TABLENAME, null, contact.getContentValues());
            } else {
                String where = Contact.ACCOUNT + "=? AND " + Contact.JID + "=?";
                String[] whereArgs = {account.getUuid(), contact.getAddress().toString()};
                db.delete(Contact.TABLENAME, where, whereArgs);
            }
        }
        db.setTransactionSuccessful();
        db.endTransaction();
        long duration = SystemClock.elapsedRealtime() - start;
        Log.d(
                Config.LOGTAG,
                account.getJid().asBareJid() + ": persisted roster in " + duration + "ms");
    }

    public List<FilePathInfo> deleteMessagesInConversation(final Conversation conversation) {
        long start = SystemClock.elapsedRealtime();
        final SQLiteDatabase db = this.getWritableDatabase();
        db.beginTransaction();
        final String[] args = {conversation.getUuid()};
        final var selection =
                "conversationUuid=? AND type in (1,2,5) AND relativeFilePath is not null AND"
                        + " sharedStorage=0";
        final var filePathInfos = getFilePathInfoInternal(selection, args);
        final int num = db.delete(Message.TABLENAME, Message.CONVERSATION + "=?", args);
        db.setTransactionSuccessful();
        db.endTransaction();
        Log.d(
                Config.LOGTAG,
                "deleted "
                        + num
                        + " messages for "
                        + conversation.getAddress().asBareJid()
                        + " in "
                        + (SystemClock.elapsedRealtime() - start)
                        + "ms");
        updateConversation(conversation);
        return filterUnusedFiles(filePathInfos);
    }

    public List<FilePathInfo> expireOldMessages(final Instant instant) {
        final String[] args = {String.valueOf(instant.toEpochMilli())};
        final var db = this.getWritableDatabase();
        final var selection =
                "type in (1,2,5) AND relativeFilePath is not null AND sharedStorage=0 AND"
                        + " timeSent<?";
        final var files = getFilePathInfoInternal(selection, args);
        db.beginTransaction();
        db.delete(Message.TABLENAME, "timeSent<?", args);
        db.setTransactionSuccessful();
        db.endTransaction();
        return filterUnusedFiles(files);
    }

    private List<FilePathInfo> filterUnusedFiles(final List<FilePathInfo> filePathInfos) {
        final var builder = new ImmutableList.Builder<FilePathInfo>();
        for (final var info : filePathInfos) {
            if (Strings.isNullOrEmpty(info.path) || info.deleted) {
                continue;
            }
            if (info.path.charAt(0) == '/') {
                final var uuids = getMessagesWithFile(new File(info.path));
                if (uuids.isEmpty()) {
                    builder.add(info);
                } else {
                    Log.d(Config.LOGTAG, "omitting " + info.path + " used by " + uuids);
                }
            }
        }
        return builder.build();
    }

    public List<ShortcutService.FrequentContact> getFrequentContacts(final int days) {
        final var db = this.getReadableDatabase();
        final String SQL =
                "select "
                        + Conversation.TABLENAME
                        + "."
                        + Conversation.UUID
                        + ","
                        + Conversation.TABLENAME
                        + "."
                        + Conversation.ACCOUNT
                        + ","
                        + Conversation.TABLENAME
                        + "."
                        + Conversation.CONTACTJID
                        + " from "
                        + Conversation.TABLENAME
                        + " join "
                        + Message.TABLENAME
                        + " on conversations.uuid=messages.conversationUuid where"
                        + " messages.status!=0 and carbon==0  and conversations.mode=0 and"
                        + " messages.timeSent>=? group by conversations.uuid order by count(body)"
                        + " desc limit 6;";


        final String[] whereArgs =
                new String[] {
                    String.valueOf(System.currentTimeMillis() - (Config.MILLISECONDS_IN_DAY * days))
                };
        final var builder = new ImmutableList.Builder<ShortcutService.FrequentContact>();
        try (final var cursor = db.rawQuery(SQL, whereArgs)) {

            while (cursor.moveToNext()) {
                builder.add(
                        new ShortcutService.FrequentContact(
                                cursor.getString(0),
                                cursor.getString(1),
                                Jid.of(cursor.getString(2))));
            }
        }
        return builder.build();
    }

    public record AccountWithOptions(Jid jid, int options) {
        public boolean isOptionSet(final int option) {
            return ((options & (1 << option)) != 0);
        }

        public static boolean hasEnabledAccount(final Collection<AccountWithOptions> accounts) {
            return Iterables.any(
                    accounts,
                    a ->
                            !Objects.requireNonNull(a).isOptionSet(Account.OPTION_DISABLED)
                                    && !a.isOptionSet(Account.OPTION_SOFT_DISABLED));
        }

        public static Collection<Jid> getAddresses(final Collection<AccountWithOptions> accounts) {
            return Collections2.transform(accounts, a -> Objects.requireNonNull(a).jid);
        }
    }
}
