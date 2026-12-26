package com.siproxygo.android.xmpp.model.pubsub.owner;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;
import com.siproxygo.android.xmpp.model.data.Data;

@XmlElement
public class Configure extends Extension {

    public Configure() {
        super(Configure.class);
    }

    public void setNode(final String node) {
        this.setAttribute("node", node);
    }

    public Data getData() {
        return this.getExtension(Data.class);
    }
}
