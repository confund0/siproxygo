package com.siproxygo.android.xmpp.model.muc.owner;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;
import com.siproxygo.android.xmpp.model.data.Data;

@XmlElement(name = "query")
public class MucOwner extends Extension {
    public MucOwner() {
        super(MucOwner.class);
    }

    public Data getConfiguration() {
        return this.getExtension(Data.class);
    }
}
