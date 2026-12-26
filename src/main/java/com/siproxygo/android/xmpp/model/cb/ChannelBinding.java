package com.siproxygo.android.xmpp.model.cb;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class ChannelBinding extends Extension {

    public ChannelBinding() {
        super(ChannelBinding.class);
    }

    public String getType() {
        return this.getAttribute("type");
    }
}
