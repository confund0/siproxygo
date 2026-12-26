package com.siproxygo.android.xmpp.model.state;

import com.siproxygo.android.annotation.XmlElement;

@XmlElement
public final class Gone extends ChatStateNotification {

    public Gone() {
        super(Gone.class);
    }
}
