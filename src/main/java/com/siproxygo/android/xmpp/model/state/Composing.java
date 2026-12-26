package com.siproxygo.android.xmpp.model.state;

import com.siproxygo.android.annotation.XmlElement;

@XmlElement
public final class Composing extends ChatStateNotification {

    public Composing() {
        super(Composing.class);
    }
}
