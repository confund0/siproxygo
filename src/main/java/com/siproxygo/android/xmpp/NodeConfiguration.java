package com.siproxygo.android.xmpp;

public class NodeConfiguration {

    public static final String ACCESS_MODEL = "pubsub#access_model";

    public enum AccessModel {
        OPEN,
        WHITELIST,
        PRESENCE
    }
}
