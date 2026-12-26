package com.siproxygo.android.xmpp.model.state;

import com.siproxygo.android.annotation.XmlElement;

@XmlElement
public final class Active extends ChatStateNotification {

    public Active() {
        super(Active.class);
    }
}
