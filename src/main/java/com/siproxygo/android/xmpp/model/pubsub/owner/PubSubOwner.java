package com.siproxygo.android.xmpp.model.pubsub.owner;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement(name = "pubsub")
public class PubSubOwner extends Extension {

    public PubSubOwner() {
        super(PubSubOwner.class);
    }
}
