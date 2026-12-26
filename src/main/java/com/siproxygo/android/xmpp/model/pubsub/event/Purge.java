package com.siproxygo.android.xmpp.model.pubsub.event;

import com.siproxygo.android.annotation.XmlElement;

@XmlElement
public class Purge extends Action {

    public Purge() {
        super(Purge.class);
    }

    public String getNode() {
        return this.getAttribute("node");
    }
}
