package com.siproxygo.android.xmpp.model.disco.items;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement(name = "query")
public class ItemsQuery extends Extension {
    public ItemsQuery() {
        super(ItemsQuery.class);
    }

    public void setNode(final String node) {
        this.setAttribute("node", node);
    }

    public String getNode() {
        return this.getAttribute("node");
    }
}
