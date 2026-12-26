package com.siproxygo.android.xmpp.model.state;

import com.siproxygo.android.annotation.XmlElement;

@XmlElement
public final class Paused extends ChatStateNotification {

    public Paused() {
        super(Paused.class);
    }
}
