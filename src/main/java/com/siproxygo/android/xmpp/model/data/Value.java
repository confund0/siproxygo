package com.siproxygo.android.xmpp.model.data;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement
public class Value extends Extension {

    public Value() {
        super(Value.class);
    }
}
