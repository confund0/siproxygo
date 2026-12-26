package com.siproxygo.android.xmpp.model.vcard;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement(name = "TYPE")
public class Type extends Extension {

    public Type() {
        super(Type.class);
    }
}
