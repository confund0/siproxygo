package com.siproxygo;

import android.graphics.Bitmap;
import android.net.Uri;
import com.siproxygo.xmpp.Jid;
import com.siproxygo.android.xmpp.model.state.Active;
import com.siproxygo.android.xmpp.model.state.ChatStateNotification;
import java.util.Locale;

public final class Config {
    public static final String LOGTAG = BuildConfig.APP_NAME.toLowerCase(Locale.US);

    public static final boolean QUICK_LOG = false;

    public static final Jid BUG_REPORTS = Jid.of("siproxygo@conversations.im");
    public static final Uri HELP = Uri.parse("https://help.conversations.im");
    public static final String MAGIC_CREATE_DOMAIN = "conversations.im";
    public static final Jid QUICKSY_DOMAIN = Jid.of("quicksy.im");

    public static final boolean USE_RANDOM_RESOURCE_ON_EVERY_BIND = false;

    public static final boolean MESSAGE_DISPLAYED_SYNCHRONIZATION = true;

    public static final boolean ALLOW_NON_TLS_CONNECTIONS =
            false;

    public static final long CONTACT_SYNC_RETRY_INTERVAL = 1000L * 60 * 5;

    public static final boolean QUICKSTART_ENABLED = true;

    public static final boolean HIDE_MESSAGE_TEXT_IN_NOTIFICATION = false;
    public static final boolean ALWAYS_NOTIFY_BY_DEFAULT = false;
    public static final boolean SUPPRESS_ERROR_NOTIFICATION = false;

    public static final int PING_MAX_INTERVAL = 300;
    public static final int IDLE_PING_INTERVAL = 600;
    public static final int CONNECT_TIMEOUT = 90;
    public static final int POST_CONNECTIVITY_CHANGE_PING_INTERVAL = 30;
    public static final int CONNECT_DISCO_TIMEOUT = 20;

    public static final int AVATAR_THUMBNAIL_SIZE = 192;
    public static final int AVATAR_THUMBNAIL_CHAR_LIMIT = 9400;
    public static final int AVATAR_FULL_SIZE = 1280;

    public static final int IMAGE_SIZE = 1920;
    public static final Bitmap.CompressFormat IMAGE_FORMAT = Bitmap.CompressFormat.JPEG;
    public static final int IMAGE_QUALITY = 75;

    public static final boolean USE_OPUS_VOICE_MESSAGES = false;

    public static final int MESSAGE_MERGE_WINDOW = 90_000;

    public static final int PAGE_SIZE = 50;
    public static final int MAX_NUM_PAGES = 3;
    public static final int MAX_SEARCH_RESULTS = 300;

    public static final int REFRESH_UI_INTERVAL = 500;

    public static final int MAX_DISPLAY_MESSAGE_CHARS = 4096;
    public static final int MAX_STORAGE_MESSAGE_CHARS = 2 * 1024 * 1024;

    public static final long MILLISECONDS_IN_DAY = 24 * 60 * 60 * 1000;

    public static final long OMEMO_AUTO_EXPIRY = 42 * MILLISECONDS_IN_DAY;

    public static final boolean REMOVE_BROKEN_DEVICES = false;
    public static final boolean OMEMO_PADDING = false;
    public static final boolean PUT_AUTH_TAG_INTO_KEY = true;
    public static final boolean AUTOMATICALLY_COMPLETE_SESSIONS = true;
    public static final boolean USE_DIRECT_JINGLE_CANDIDATES = true;
    public static final boolean USE_JINGLE_MESSAGE_INIT = true;

    public static final boolean ENABLE_CAPS_CACHE = true;

    public static final boolean ENABLE_HTTP_UPLOAD = true;
    public static final boolean EXTENDED_SM_LOGGING = false;
    public static final boolean BACKGROUND_STANZA_LOGGING =
            false;
    public static final boolean RESET_ATTEMPT_COUNT_ON_NETWORK_CHANGE =
            true;

    public static final boolean ENCRYPT_ON_HTTP_UPLOADED = false;

    public static final boolean X509_VERIFICATION =
            false;
    public static final boolean REQUIRE_RTP_VERIFICATION =
            false;
    public static final boolean JINGLE_MESSAGE_INIT_STRICT_OFFLINE_CHECK = false;
    public static final boolean JINGLE_MESSAGE_INIT_STRICT_DEVICE_TIMEOUT = false;
    public static final long DEVICE_DISCOVERY_TIMEOUT = 12_000;

    public static final boolean IGNORE_ID_REWRITE_IN_MUC = true;
    public static final boolean MUC_LEAVE_BEFORE_JOIN = false;
    public static final boolean TREAT_MULTI_CONTENT_AS_INVALID = false;

    public static final Class<? extends ChatStateNotification> DEFAULT_CHAT_STATE = Active.class;
    public static final int TYPING_TIMEOUT = 8;

    public static final int EXPIRY_INTERVAL = 30 * 60 * 1000;

    private Config() {}

    public static final class Map {
        public static final double INITIAL_ZOOM_LEVEL = 4;
        public static final double FINAL_ZOOM_LEVEL = 15;
        public static final int MY_LOCATION_INDICATOR_SIZE = 10;
        public static final int MY_LOCATION_INDICATOR_OUTLINE_SIZE = 3;
        public static final long LOCATION_FIX_TIME_DELTA = 1000 * 10;
        public static final float LOCATION_FIX_SPACE_DELTA = 10;
        public static final int LOCATION_FIX_SIGNIFICANT_TIME_DELTA = 1000 * 60 * 2;
    }

    public static final int QUOTE_MAX_DEPTH = 7;
    public static final int QUOTING_MAX_DEPTH = 2;
}
