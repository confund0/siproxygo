package com.siproxygo.android.xmpp.model.disco.items;

import androidx.annotation.Nullable;

import com.siproxygo.xmpp.Jid;
import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Item extends Extension {
    public Item() {
        super(Item.class);
    }

    public Jid getJid() {
        return getAttributeAsJid("jid");
    }

    public @Nullable String getNode() {
        return this.getAttribute("node");
    }
}
