package com.siproxygo.android.xmpp.model.pubsub.owner;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Delete extends Extension {

    public Delete() {
        super(Delete.class);
    }

    public void setNode(final String node) {
        this.setAttribute("node", node);
    }
}
