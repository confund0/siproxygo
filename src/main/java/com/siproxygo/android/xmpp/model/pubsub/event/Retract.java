package com.siproxygo.android.xmpp.model.pubsub.event;

import com.siproxygo.android.annotation.XmlElement;

@XmlElement
public class Retract extends Action {

    public Retract() {
        super(Retract.class);
    }

    public String getId() {
        return this.getAttribute("id");
    }
}
