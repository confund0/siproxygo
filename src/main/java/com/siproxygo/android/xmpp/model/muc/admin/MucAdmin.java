package com.siproxygo.android.xmpp.model.muc.admin;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;
import java.util.Collection;

@XmlElement(name = "query")
public class MucAdmin extends Extension {

    public MucAdmin() {
        super(MucAdmin.class);
    }

    public Collection<Item> getItems() {
        return this.getExtensions(Item.class);
    }
}
