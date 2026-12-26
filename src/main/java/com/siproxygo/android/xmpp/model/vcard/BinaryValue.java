package com.siproxygo.android.xmpp.model.vcard;

import com.siproxygo.android.annotation.XmlElement;
import com.siproxygo.android.xmpp.model.ByteContent;
import com.siproxygo.android.xmpp.model.Extension;

@XmlElement(name = "BINVAL")
public class BinaryValue extends Extension implements ByteContent {

    public BinaryValue() {
        super(BinaryValue.class);
    }
}
