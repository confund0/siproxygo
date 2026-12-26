package com.siproxygo.android.xmpp.model.state;

import com.siproxygo.android.annotation.XmlElement;

@XmlElement
public final class Inactive extends ChatStateNotification {

    public Inactive() {
        super(Inactive.class);
    }
}
